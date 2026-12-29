package com.kasumio.evidence;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Immutable snapshot of an Evidence item at a specific submission or edit.
 */
@Entity
@Table(name = "evidence_versions")
public class EvidenceVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evidence_id", nullable = false)
    private Evidence evidence;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(nullable = false)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "evidence_url", nullable = false, length = 1024)
    private String evidenceUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_type", nullable = false, length = 50)
    private EvidenceType evidenceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 50)
    private EvidenceSourceType sourceType = EvidenceSourceType.OTHER;

    @Column(name = "commit_sha", length = 64)
    private String commitSha;

    @Column(name = "sha256_hash", nullable = false, length = 64)
    private String sha256Hash;

    @Column(name = "contribution_declaration", columnDefinition = "TEXT")
    private String contributionDeclaration;

    @Column(name = "screenshot_key", length = 255)
    private String screenshotKey;

    @Column(name = "is_current", nullable = false)
    private boolean current = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public EvidenceVersion() {}

    public EvidenceVersion(Evidence evidence, int versionNumber, String title, String description,
                           String evidenceUrl, EvidenceType evidenceType, EvidenceSourceType sourceType,
                           String commitSha, String sha256Hash, String contributionDeclaration) {
        this.evidence = evidence;
        this.versionNumber = versionNumber;
        this.title = title;
        this.description = description;
        this.evidenceUrl = evidenceUrl;
        this.evidenceType = evidenceType;
        this.sourceType = sourceType != null ? sourceType : EvidenceSourceType.OTHER;
        this.commitSha = commitSha;
        this.sha256Hash = sha256Hash;
        this.contributionDeclaration = contributionDeclaration;
        this.current = true;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Evidence getEvidence() { return evidence; }
    public int getVersionNumber() { return versionNumber; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getEvidenceUrl() { return evidenceUrl; }
    public EvidenceType getEvidenceType() { return evidenceType; }
    public EvidenceSourceType getSourceType() { return sourceType; }
    public String getCommitSha() { return commitSha; }
    public String getSha256Hash() { return sha256Hash; }
    public String getContributionDeclaration() { return contributionDeclaration; }
    public String getScreenshotKey() { return screenshotKey; }
    public void setScreenshotKey(String screenshotKey) { this.screenshotKey = screenshotKey; }
    public boolean isCurrent() { return current; }
    public void setCurrent(boolean current) { this.current = current; }
    public Instant getCreatedAt() { return createdAt; }
}
