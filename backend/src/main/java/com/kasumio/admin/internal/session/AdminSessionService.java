package com.kasumio.admin.internal.session;

import com.kasumio.auth.AdminAuthPolicy;
import com.kasumio.auth.AdminSessionVerifier;
import com.kasumio.auth.JwtAuthenticationFilter;
import com.kasumio.auth.JwtTokenProvider;
import com.kasumio.user.User;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Service
public class AdminSessionService implements AdminSessionVerifier {

    private final AdminSessionRepository sessionRepository;
    private final JwtTokenProvider tokenProvider;
    private final AdminAuthPolicy authPolicy;

    public AdminSessionService(AdminSessionRepository sessionRepository,
                               JwtTokenProvider tokenProvider,
                               AdminAuthPolicy authPolicy) {
        this.sessionRepository = sessionRepository;
        this.tokenProvider = tokenProvider;
        this.authPolicy = authPolicy;
    }

    @Transactional
    public IssuedSession issueSession(User admin, List<String> amr) {
        String jti = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Instant expiresAt = now.plusMillis(tokenProvider.getAdminExpirationMs());
        Instant absoluteExpiresAt = now.plusMillis(authPolicy.getSessionMaxAgeMs());

        AdminSession session = new AdminSession(
                jti,
                admin.getId(),
                String.join(",", amr),
                now,
                expiresAt,
                absoluteExpiresAt
        );
        sessionRepository.save(session);

        String jwt = tokenProvider.generateAdminSessionToken(admin, jti, amr);
        ResponseCookie cookie = buildSessionCookie(jwt, tokenProvider.getAdminExpirationMs() / 1000L);
        return new IssuedSession(jti, jwt, cookie, expiresAt, absoluteExpiresAt);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isSessionActive(String jti, Long userId, List<String> amr) {
        if (jti == null || userId == null || !authPolicy.hasRequiredAmr(amr)) {
            return false;
        }
        return sessionRepository.findByJti(jti)
                .map(s -> !s.isRevoked()
                        && s.getUserId().equals(userId)
                        && Instant.now().isBefore(s.getExpiresAt())
                        && Instant.now().isBefore(s.getAbsoluteExpiresAt())
                        && Arrays.asList(s.getAmr().split(",")).containsAll(amr))
                .orElse(false);
    }

    @Transactional
    public ResponseCookie renewIfEligible(String jti, User admin) {
        AdminSession session = sessionRepository.findByJti(jti).orElse(null);
        if (session == null || session.isRevoked()) {
            return null;
        }
        Instant now = Instant.now();
        if (!now.isBefore(session.getAbsoluteExpiresAt())) {
            return null;
        }
        Instant candidateExpiry = now.plusMillis(tokenProvider.getAdminExpirationMs());
        Instant newExpiry = candidateExpiry.isAfter(session.getAbsoluteExpiresAt())
                ? session.getAbsoluteExpiresAt()
                : candidateExpiry;
        session.setExpiresAt(newExpiry);
        sessionRepository.save(session);

        List<String> amr = Arrays.asList(session.getAmr().split(","));
        String renewedJwt = tokenProvider.generateAdminSessionToken(admin, jti, amr);
        long maxAge = Math.max(1L, newExpiry.getEpochSecond() - now.getEpochSecond());
        return buildSessionCookie(renewedJwt, maxAge);
    }

    @Transactional
    public void revokeByJti(String jti, String reason) {
        if (jti == null) return;
        sessionRepository.findByJti(jti).ifPresent(s -> {
            if (!s.isRevoked()) {
                s.setRevoked(true);
                s.setRevokedAt(Instant.now());
                s.setRevocationReason(reason);
                sessionRepository.save(s);
            }
        });
    }

    @Override
    @Transactional
    public void revokeAllForUser(Long userId, String reason) {
        if (userId == null) return;
        Instant now = Instant.now();
        List<AdminSession> active = sessionRepository.findByUserIdAndRevokedFalse(userId);
        for (AdminSession s : active) {
            s.setRevoked(true);
            s.setRevokedAt(now);
            s.setRevocationReason(reason);
        }
        sessionRepository.saveAll(active);
    }

    public ResponseCookie buildSessionCookie(String token, long maxAgeSeconds) {
        return ResponseCookie.from(JwtAuthenticationFilter.ADMIN_SESSION_COOKIE, token)
                .httpOnly(true)
                .secure(authPolicy.isCookieSecure())
                .sameSite("Strict")
                .path("/")
                .maxAge(maxAgeSeconds)
                .build();
    }

    public ResponseCookie buildLogoutCookie() {
        return ResponseCookie.from(JwtAuthenticationFilter.ADMIN_SESSION_COOKIE, "")
                .httpOnly(true)
                .secure(authPolicy.isCookieSecure())
                .sameSite("Strict")
                .path("/")
                .maxAge(0)
                .build();
    }

    public record IssuedSession(String jti, String jwt, ResponseCookie cookie, Instant expiresAt, Instant absoluteExpiresAt) {}
}
