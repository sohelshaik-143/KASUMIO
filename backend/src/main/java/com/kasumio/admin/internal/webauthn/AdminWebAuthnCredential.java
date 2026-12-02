package com.kasumio.admin.internal.webauthn;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_webauthn_credentials")
public class AdminWebAuthnCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "credential_id", nullable = false, unique = true, length = 512)
    private String credentialId;

    @Column(name = "public_key_spki", nullable = false, columnDefinition = "TEXT")
    private String publicKeySpki;

    @Column(nullable = false, length = 32)
    private String algorithm;

    @Column(name = "sign_count", nullable = false)
    private long signCount = 0;

    @Column(length = 128)
    private String label;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    public AdminWebAuthnCredential() {}

    public AdminWebAuthnCredential(Long userId, String credentialId, String publicKeySpki, String algorithm, long signCount, String label) {
        this.userId = userId;
        this.credentialId = credentialId;
        this.publicKeySpki = publicKeySpki;
        this.algorithm = algorithm;
        this.signCount = signCount;
        this.label = label;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getCredentialId() { return credentialId; }
    public String getPublicKeySpki() { return publicKeySpki; }
    public String getAlgorithm() { return algorithm; }
    public long getSignCount() { return signCount; }
    public void setSignCount(long signCount) { this.signCount = signCount; }
    public String getLabel() { return label; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastUsedAt() { return lastUsedAt; }
    public void setLastUsedAt(Instant lastUsedAt) { this.lastUsedAt = lastUsedAt; }
}
