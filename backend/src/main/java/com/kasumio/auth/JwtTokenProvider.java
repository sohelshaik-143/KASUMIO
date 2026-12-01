package com.kasumio.auth;

import com.kasumio.user.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Component
public class JwtTokenProvider {

    public static final String DEFAULT_DEV_SECRET = "kasumio_super_secure_jwt_secret_key_with_at_least_256_bits_length_123456";

    private final SecretKey secretKey;
    private final long expirationMs;
    private final long adminExpirationMs;

    @org.springframework.beans.factory.annotation.Autowired
    public JwtTokenProvider(
            @Value("${kasumio.jwt.secret:}") String secret,
            @Value("${kasumio.jwt.expiration-ms}") long expirationMs,
            @Value("${kasumio.jwt.admin-expiration-ms:7200000}") long adminExpirationMs,
            @Value("${spring.profiles.active:local}") String activeProfile) {
        if (secret == null || secret.trim().isEmpty()) {
            throw new IllegalStateException("Missing required configuration: 'kasumio.jwt.secret'. Application cannot start without a valid JWT secret.");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("kasumio.jwt.secret must be at least 256 bits (32 bytes) long.");
        }
        boolean isDevOrTest = "local".equalsIgnoreCase(activeProfile) || "test".equalsIgnoreCase(activeProfile);
        if (!isDevOrTest && DEFAULT_DEV_SECRET.equals(secret.trim())) {
            throw new IllegalStateException("Hardcoded default JWT secret is strictly prohibited outside local/test development environments. Please configure JWT_SECRET.");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.adminExpirationMs = adminExpirationMs;
    }

    public JwtTokenProvider(String secret, long expirationMs, String activeProfile) {
        this(secret, expirationMs, 7200000L, activeProfile);
    }

    public String generateToken(User user) {
        Date now = new Date();
        long ttl = user.getRole() == com.kasumio.user.Role.ADMIN ? adminExpirationMs : expirationMs;
        Date expiryDate = new Date(now.getTime() + ttl);

        return Jwts.builder()
                .subject(user.getEmail())
                .claim("id", user.getId())
                .claim("role", user.getRole().name())
                .claim("tv", user.getTokenVersion())
                .claim("organizationId", user.getOrganization() != null ? user.getOrganization().getId() : null)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(secretKey)
                .compact();
    }

    public String getEmailFromToken(String token) {
        return getClaims(token).getSubject();
    }

    public Integer getTokenVersionFromToken(String token) {
        Number tv = getClaims(token).get("tv", Number.class);
        return tv != null ? tv.intValue() : 0;
    }

    private Claims getClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean validateToken(String token) {
        try {
            Jwts.parser()
                    .verifyWith(secretKey)
                    .build()
                    .parseSignedClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }
}
