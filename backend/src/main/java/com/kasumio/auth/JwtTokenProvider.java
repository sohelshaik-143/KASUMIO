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
import java.util.List;

@Component
public class JwtTokenProvider {

    public static final String OLD_COMMITTED_SECRET = "kasumio_super_secure_jwt_secret_key_with_at_least_256_bits_length_123456";
    public static final String TOKEN_TYPE_USER = "USER";
    public static final String TOKEN_TYPE_ADMIN_PRE_AUTH = "ADMIN_PRE_AUTH";
    public static final String TOKEN_TYPE_ADMIN_SESSION = "ADMIN_SESSION";

    private final SecretKey secretKey;
    private final long expirationMs;
    private final long adminExpirationMs;
    private final long adminPreAuthExpirationMs;

    @org.springframework.beans.factory.annotation.Autowired
    public JwtTokenProvider(
            @Value("${kasumio.jwt.secret:}") String secret,
            @Value("${kasumio.jwt.expiration-ms:86400000}") long expirationMs,
            @Value("${kasumio.jwt.admin-expiration-ms:900000}") long adminExpirationMs,
            @Value("${kasumio.jwt.admin-preauth-expiration-ms:300000}") long adminPreAuthExpirationMs) {
        if (secret == null || secret.trim().isEmpty()) {
            throw new IllegalStateException("Missing required configuration: 'kasumio.jwt.secret'. Application cannot start without a valid JWT secret.");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("kasumio.jwt.secret must be at least 256 bits (32 bytes) long.");
        }
        if (OLD_COMMITTED_SECRET.equals(secret.trim())) {
            throw new IllegalStateException("Committed default JWT secret is strictly prohibited in all environments. Configure JWT_SECRET.");
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.adminExpirationMs = Math.min(adminExpirationMs, 900_000L);
        this.adminPreAuthExpirationMs = Math.min(adminPreAuthExpirationMs, 300_000L);
    }

    public JwtTokenProvider(String secret, long expirationMs, String activeProfile) {
        this(secret, expirationMs, 900_000L, 300_000L);
    }

    public String generateToken(User user) {
        if (user.getRole() == com.kasumio.user.Role.ADMIN) {
            throw new IllegalStateException("Admin sessions must be issued via multi-step admin authentication.");
        }
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMs);

        return Jwts.builder()
                .subject(user.getEmail())
                .claim("id", user.getId())
                .claim("role", user.getRole().name())
                .claim("tv", user.getTokenVersion())
                .claim("type", TOKEN_TYPE_USER)
                .claim("organizationId", user.getOrganization() != null ? user.getOrganization().getId() : null)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(secretKey)
                .compact();
    }

    public String generateAdminPreAuthToken(User user, String stage, List<String> amr, String jti) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + adminPreAuthExpirationMs);

        return Jwts.builder()
                .id(jti)
                .subject(user.getEmail())
                .claim("id", user.getId())
                .claim("role", user.getRole().name())
                .claim("tv", user.getTokenVersion())
                .claim("type", TOKEN_TYPE_ADMIN_PRE_AUTH)
                .claim("stage", stage)
                .claim("amr", amr)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(secretKey)
                .compact();
    }

    public String generateAdminSessionToken(User user, String jti, List<String> amr) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + adminExpirationMs);

        return Jwts.builder()
                .id(jti)
                .subject(user.getEmail())
                .claim("id", user.getId())
                .claim("role", user.getRole().name())
                .claim("tv", user.getTokenVersion())
                .claim("type", TOKEN_TYPE_ADMIN_SESSION)
                .claim("amr", amr)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(secretKey)
                .compact();
    }

    public String getEmailFromToken(String token) {
        return parseClaims(token).getSubject();
    }

    public Integer getTokenVersionFromToken(String token) {
        Number tv = parseClaims(token).get("tv", Number.class);
        return tv != null ? tv.intValue() : 0;
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public long getAdminExpirationMs() {
        return adminExpirationMs;
    }

    public long getAdminPreAuthExpirationMs() {
        return adminPreAuthExpirationMs;
    }
}
