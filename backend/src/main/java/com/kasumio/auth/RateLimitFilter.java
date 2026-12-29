package com.kasumio.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Configurable sliding-window rate limiter across sensitive public, student, recruiter, and admin endpoints.
 * Relies on Spring's forward-headers-strategy for proxy-resolved remoteAddr rather than trusting raw X-Forwarded-For.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final int loginLimitPerMin;
    private final int registerLimitPerHour;
    private final int evidenceWriteLimitPerHour;
    private final int assessmentExecLimitPerMin;
    private final int telemetryIntervalSec;
    private final int adminAuthLimitPerMin;
    private final int readLimitPerMin;

    private static final int MAX_BUCKETS = 10_000;
    private static final long MAX_STALE_WINDOW_MS = 3_600_000L;

    private final Map<String, Deque<Long>> requestLog = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger requestCounter = new java.util.concurrent.atomic.AtomicInteger();

    public RateLimitFilter(
            @Value("${kasumio.ratelimit.login-per-min:20}") int loginLimitPerMin,
            @Value("${kasumio.ratelimit.register-per-hour:10}") int registerLimitPerHour,
            @Value("${kasumio.ratelimit.evidence-per-hour:30}") int evidenceWriteLimitPerHour,
            @Value("${kasumio.ratelimit.assessment-exec-per-min:15}") int assessmentExecLimitPerMin,
            @Value("${kasumio.ratelimit.telemetry-interval-sec:2}") int telemetryIntervalSec,
            @Value("${kasumio.ratelimit.admin-auth-per-min:10}") int adminAuthLimitPerMin,
            @Value("${kasumio.ratelimit.read-per-min:120}") int readLimitPerMin) {
        this.loginLimitPerMin = loginLimitPerMin;
        this.registerLimitPerHour = registerLimitPerHour;
        this.evidenceWriteLimitPerHour = evidenceWriteLimitPerHour;
        this.assessmentExecLimitPerMin = assessmentExecLimitPerMin;
        this.telemetryIntervalSec = telemetryIntervalSec;
        this.adminAuthLimitPerMin = adminAuthLimitPerMin;
        this.readLimitPerMin = readLimitPerMin;
    }

    public void resetForTesting() {
        requestLog.clear();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        String method = request.getMethod();

        if ("OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        Rule rule = resolveRule(uri, method);
        if (rule != null) {
            long now = System.currentTimeMillis();
            if (requestCounter.incrementAndGet() % 256 == 0 || requestLog.size() > MAX_BUCKETS) {
                evictStaleBuckets(now);
            }
            String clientKey = resolveRateLimitKey(request, rule);

            Deque<Long> timestamps = requestLog.computeIfAbsent(clientKey, k -> new ArrayDeque<>());
            synchronized (timestamps) {
                while (!timestamps.isEmpty() && now - timestamps.peekFirst() > rule.windowMs()) {
                    timestamps.pollFirst();
                }
                if (timestamps.size() >= rule.limit()) {
                    long retryAfterSec = Math.max(1L, rule.windowMs() / 1000L);
                    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setHeader("Retry-After", String.valueOf(retryAfterSec));
                    response.getWriter().write("{\"status\":429,\"error\":\"Too Many Requests\",\"message\":\"Rate limit exceeded. Please wait before retrying.\"}");
                    return;
                }
                timestamps.addLast(now);
            }
        }

        filterChain.doFilter(request, response);
    }

    private Rule resolveRule(String uri, String method) {
        if (uri.startsWith("/api/auth/register") && "POST".equalsIgnoreCase(method)) {
            return new Rule("register", registerLimitPerHour, 3_600_000L, true);
        }
        if (uri.startsWith("/api/auth/login") && "POST".equalsIgnoreCase(method)) {
            return new Rule("login", loginLimitPerMin, 60_000L, true);
        }
        if ((uri.startsWith("/api/admin/auth") || uri.startsWith("/api/admin/mfa") || uri.startsWith("/api/admin/reauth")) && "POST".equalsIgnoreCase(method)) {
            return new Rule("admin-auth", adminAuthLimitPerMin, 60_000L, true);
        }
        if (uri.startsWith("/api/evidence") && ("POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method))) {
            return new Rule("evidence-write", evidenceWriteLimitPerHour, 3_600_000L, false);
        }
        if (uri.contains("/run-code") || uri.endsWith("/submit")) {
            return new Rule("assessment-exec", assessmentExecLimitPerMin, 60_000L, false);
        }
        if (uri.endsWith("/telemetry") && "POST".equalsIgnoreCase(method)) {
            return new Rule("telemetry:" + uri, 1, telemetryIntervalSec * 1000L, false);
        }
        if (uri.startsWith("/api/discovery/candidates/discover") && "POST".equalsIgnoreCase(method)) {
            return new Rule("discovery-write", 30, 60_000L, false);
        }
        if ("GET".equalsIgnoreCase(method) && uri.startsWith("/api/")) {
            return new Rule("api-read", readLimitPerMin, 60_000L, false);
        }
        return null;
    }

    private String resolveRateLimitKey(HttpServletRequest request, Rule rule) {
        if (!rule.ipOnly()) {
            var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && auth.getName() != null
                    && !"anonymousUser".equals(auth.getName())) {
                return "user:" + auth.getName() + ":" + rule.bucketKey();
            }
        }
        return "ip:" + resolveClientIp(request) + ":" + rule.bucketKey();
    }

    private void evictStaleBuckets(long now) {
        requestLog.entrySet().removeIf(entry -> {
            Deque<Long> q = entry.getValue();
            synchronized (q) {
                while (!q.isEmpty() && now - q.peekFirst() > MAX_STALE_WINDOW_MS) {
                    q.pollFirst();
                }
                return q.isEmpty();
            }
        });
        if (requestLog.size() > MAX_BUCKETS) {
            requestLog.clear();
        }
    }

    private String resolveClientIp(HttpServletRequest request) {
        String addr = request.getRemoteAddr();
        return (addr != null && !addr.isBlank()) ? addr : "unknown";
    }

    private record Rule(String bucketKey, int limit, long windowMs, boolean ipOnly) {}
}
