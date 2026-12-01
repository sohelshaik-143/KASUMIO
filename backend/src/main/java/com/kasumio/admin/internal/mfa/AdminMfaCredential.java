package com.kasumio.admin.internal.mfa;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_mfa_credentials")
public class AdminMfaCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "totp_secret", nullable = false, length = 128)
    private String totpSecret;

    @Column(nullable = false)
    private boolean enabled = false;

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AdminMfaCredential() {}

    public AdminMfaCredential(Long userId, String totpSecret) {
        this.userId = userId;
        this.totpSecret = totpSecret;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getTotpSecret() { return totpSecret; }
    public void setTotpSecret(String totpSecret) { this.totpSecret = totpSecret; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Instant getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
