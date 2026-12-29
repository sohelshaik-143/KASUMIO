package com.kasumio.verifier;

import com.kasumio.evidence.Evidence;
import com.kasumio.student.Student;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Candidate challenge/appeal against a verification decision.
 */
@Entity
@Table(name = "evidence_disputes")
public class EvidenceDispute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "case_id", nullable = false)
    private VerificationCase verificationCase;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evidence_id", nullable = false)
    private Evidence evidence;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @Column(name = "original_verifier_id")
    private Long originalVerifierId;

    @Column(name = "second_case_id")
    private Long secondCaseId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DisputeStatus status = DisputeStatus.OPEN;

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    public EvidenceDispute() {}

    public EvidenceDispute(VerificationCase verificationCase, Evidence evidence, Student student,
                           Long originalVerifierId, String reason) {
        this.verificationCase = verificationCase;
        this.evidence = evidence;
        this.student = student;
        this.originalVerifierId = originalVerifierId;
        this.reason = reason;
        this.status = DisputeStatus.OPEN;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public VerificationCase getVerificationCase() { return verificationCase; }
    public Evidence getEvidence() { return evidence; }
    public Student getStudent() { return student; }
    public Long getOriginalVerifierId() { return originalVerifierId; }
    public Long getSecondCaseId() { return secondCaseId; }
    public void setSecondCaseId(Long secondCaseId) { this.secondCaseId = secondCaseId; }
    public String getReason() { return reason; }
    public DisputeStatus getStatus() { return status; }
    public void setStatus(DisputeStatus status) { this.status = status; }
    public String getResolutionNote() { return resolutionNote; }
    public void setResolutionNote(String resolutionNote) { this.resolutionNote = resolutionNote; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
}
