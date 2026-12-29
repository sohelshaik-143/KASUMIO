package com.kasumio.verifier;

import com.kasumio.evidence.Evidence;
import com.kasumio.evidence.EvidenceVersion;
import com.kasumio.student.Student;
import com.kasumio.user.User;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Independent human verification case for a specific evidence version.
 */
@Entity
@Table(name = "verification_cases")
public class VerificationCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evidence_id", nullable = false)
    private Evidence evidence;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evidence_version_id", nullable = false)
    private EvidenceVersion evidenceVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_verifier_id")
    private User assignedVerifier;

    @Column(name = "domain_tag", nullable = false, length = 100)
    private String domainTag;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_tier", nullable = false, length = 32)
    private ReviewTier reviewTier = ReviewTier.INITIAL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CaseStatus status = CaseStatus.OPEN;

    @Column(name = "trigger_reason", nullable = false)
    private String triggerReason;

    @Column(name = "coi_attested", nullable = false)
    private boolean coiAttested = false;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public VerificationCase() {}

    public VerificationCase(Evidence evidence, EvidenceVersion evidenceVersion, Student student,
                            String domainTag, ReviewTier reviewTier, String triggerReason) {
        this.evidence = evidence;
        this.evidenceVersion = evidenceVersion;
        this.student = student;
        this.domainTag = domainTag != null ? domainTag.toUpperCase() : "GENERAL";
        this.reviewTier = reviewTier != null ? reviewTier : ReviewTier.INITIAL;
        this.status = CaseStatus.OPEN;
        this.triggerReason = triggerReason;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Evidence getEvidence() { return evidence; }
    public EvidenceVersion getEvidenceVersion() { return evidenceVersion; }
    public Student getStudent() { return student; }
    public User getAssignedVerifier() { return assignedVerifier; }
    public void setAssignedVerifier(User assignedVerifier) { this.assignedVerifier = assignedVerifier; }
    public String getDomainTag() { return domainTag; }
    public ReviewTier getReviewTier() { return reviewTier; }
    public CaseStatus getStatus() { return status; }
    public void setStatus(CaseStatus status) { this.status = status; }
    public String getTriggerReason() { return triggerReason; }
    public boolean isCoiAttested() { return coiAttested; }
    public void setCoiAttested(boolean coiAttested) { this.coiAttested = coiAttested; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
