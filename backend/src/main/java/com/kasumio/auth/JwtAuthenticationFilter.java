package com.kasumio.auth;

import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String ADMIN_SESSION_COOKIE = "kasumio_admin_session";
    public static final String ATTR_ADMIN_AMR = "kasumio.admin.amr";
    public static final String ATTR_ADMIN_JTI = "kasumio.admin.jti";
    public static final String ATTR_ADMIN_STAGE = "kasumio.admin.stage";

    private final JwtTokenProvider tokenProvider;
    private final CustomUserDetailsService userDetailsService;
    private final UserRepository userRepository;
    private final AdminAuthPolicy adminAuthPolicy;
    private final Optional<AdminSessionVerifier> adminSessionVerifier;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
                                   CustomUserDetailsService userDetailsService,
                                   UserRepository userRepository,
                                   AdminAuthPolicy adminAuthPolicy,
                                   Optional<AdminSessionVerifier> adminSessionVerifier) {
        this.tokenProvider = tokenProvider;
        this.userDetailsService = userDetailsService;
        this.userRepository = userRepository;
        this.adminAuthPolicy = adminAuthPolicy;
        this.adminSessionVerifier = adminSessionVerifier;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        String token = extractToken(request, uri);

        if (StringUtils.hasText(token) && tokenProvider.validateToken(token)) {
            Claims claims = tokenProvider.parseClaims(token);
            String email = claims.getSubject();
            Number tvNum = claims.get("tv", Number.class);
            int tokenVersion = tvNum != null ? tvNum.intValue() : 0;
            String tokenType = claims.get("type", String.class);
            if (!StringUtils.hasText(tokenType)) {
                tokenType = JwtTokenProvider.TOKEN_TYPE_USER;
            }

            Optional<User> userOpt = userRepository.findByEmail(email);
            if (userOpt.isPresent()) {
                User user = userOpt.get();

                if (user.getStatus() != UserStatus.ACTIVE || user.getTokenVersion() != tokenVersion) {
                    rejectUnauthorized(response, "Session is no longer valid.");
                    return;
                }

                if (JwtTokenProvider.TOKEN_TYPE_ADMIN_PRE_AUTH.equals(tokenType)) {
                    if (!isAllowedPreAuthEndpoint(uri) || !adminAuthPolicy.isOwnerAdmin(user)) {
                        rejectUnauthorized(response, "Pre-authentication token is not valid for this endpoint.");
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    List<String> amr = claims.get("amr", List.class);
                    request.setAttribute(ATTR_ADMIN_AMR, amr != null ? amr : List.of());
                    request.setAttribute(ATTR_ADMIN_JTI, claims.getId());
                    request.setAttribute(ATTR_ADMIN_STAGE, claims.get("stage", String.class));
                } else if (user.getRole() == Role.ADMIN) {
                    if (!JwtTokenProvider.TOKEN_TYPE_ADMIN_SESSION.equals(tokenType)
                            || !adminAuthPolicy.isOwnerAdmin(user)) {
                        rejectUnauthorized(response, "Administrator session required.");
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    List<String> amr = claims.get("amr", List.class);
                    String jti = claims.getId();
                    if (!adminAuthPolicy.hasRequiredAmr(amr)
                            || adminSessionVerifier.isEmpty()
                            || !adminSessionVerifier.get().isSessionActive(jti, user.getId(), amr)) {
                        rejectUnauthorized(response, "Administrator session expired, revoked, or incomplete.");
                        return;
                    }
                    request.setAttribute(ATTR_ADMIN_AMR, amr);
                    request.setAttribute(ATTR_ADMIN_JTI, jti);
                }

                UserDetails userDetails = userDetailsService.loadUserByUsername(email);
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }

        filterChain.doFilter(request, response);
    }

    private String extractToken(HttpServletRequest request, String uri) {
        if (uri.startsWith("/api/admin/auth")) {
            String preAuth = request.getHeader("X-Admin-PreAuth");
            if (StringUtils.hasText(preAuth)) {
                return preAuth.trim();
            }
            String cookieToken = readCookie(request, ADMIN_SESSION_COOKIE);
            if (StringUtils.hasText(cookieToken)) {
                return cookieToken;
            }
            return readBearer(request);
        }
        if (uri.startsWith("/api/admin")) {
            String cookieToken = readCookie(request, ADMIN_SESSION_COOKIE);
            if (StringUtils.hasText(cookieToken)) {
                return cookieToken;
            }
            return readBearer(request);
        }
        return readBearer(request);
    }

    private String readBearer(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }

    private String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName()) && StringUtils.hasText(c.getValue())) {
                return c.getValue();
            }
        }
        return null;
    }

    private boolean isAllowedPreAuthEndpoint(String uri) {
        return uri.startsWith("/api/admin/auth/webauthn")
                || uri.startsWith("/api/admin/auth/face")
                || uri.equals("/api/admin/auth/recovery")
                || uri.equals("/api/admin/auth/status");
    }

    private void rejectUnauthorized(HttpServletResponse response, String message) throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"" + message + "\"}");
    }
}
