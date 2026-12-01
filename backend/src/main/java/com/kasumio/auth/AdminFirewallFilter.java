package com.kasumio.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Application-layer firewall for /api/admin/** and /actuator/** endpoints.
 * When KASUMIO_ADMIN_ALLOWED_IPS (kasumio.admin.allowed-ips) is configured,
 * only requests from allowlisted IPs/CIDRs are permitted.
 */
@Component
public class AdminFirewallFilter extends OncePerRequestFilter {

    private final List<IpAddressMatcher> allowedMatchers = new ArrayList<>();

    public AdminFirewallFilter(@Value("${kasumio.admin.allowed-ips:}") String allowedIps) {
        if (allowedIps != null && !allowedIps.isBlank()) {
            for (String entry : allowedIps.split(",")) {
                String trimmed = entry.trim();
                if (!trimmed.isEmpty()) {
                    allowedMatchers.add(new IpAddressMatcher(trimmed));
                }
            }
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        boolean isAdminSurface = uri.startsWith("/api/admin") || uri.startsWith("/actuator");

        if (isAdminSurface && !allowedMatchers.isEmpty()) {
            String remoteIp = request.getRemoteAddr();
            boolean allowed = remoteIp != null && allowedMatchers.stream().anyMatch(m -> m.matches(remoteIp));
            if (!allowed) {
                response.setStatus(HttpStatus.FORBIDDEN.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.getWriter().write("{\"status\":403,\"error\":\"Forbidden\",\"message\":\"Admin access denied from this network address.\"}");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }
}
