package com.kasumio.admin.internal.face;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_face_enrollments")
public class AdminFaceEnrollment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, unique = true)
    private Long userId;

    @Column(name = "encrypted_embedding", nullable = false, columnDefinition = "TEXT")
    private String encryptedEmbedding;

    @Column(name = "consent_granted", nullable = false)
    private boolean consentGranted = false;

    @Column(name = "consent_version", nullable = false, length = 32)
    private String consentVersion;

    @Column(name = "consented_at", nullable = false)
    private Instant consentedAt;

    @Column(name = "retention_expires_at", nullable = false)
    private Instant retentionExpiresAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public AdminFaceEnrollment() {}

    public AdminFaceEnrollment(Long userId, String encryptedEmbedding, boolean consentGranted,
                               String consentVersion, Instant consentedAt, Instant retentionExpiresAt) {
        this.userId = userId;
        this.encryptedEmbedding = encryptedEmbedding;
        this.consentGranted = consentGranted;
        this.consentVersion = consentVersion;
        this.consentedAt = consentedAt;
        this.retentionExpiresAt = retentionExpiresAt;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getEncryptedEmbedding() { return encryptedEmbedding; }
    public void setEncryptedEmbedding(String encryptedEmbedding) { this.encryptedEmbedding = encryptedEmbedding; }
    public boolean isConsentGranted() { return consentGranted; }
    public String getConsentVersion() { return consentVersion; }
    public Instant getConsentedAt() { return consentedAt; }
    public Instant getRetentionExpiresAt() { return retentionExpiresAt; }
    public void setRetentionExpiresAt(Instant retentionExpiresAt) { this.retentionExpiresAt = retentionExpiresAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
