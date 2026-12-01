package com.kasumio.admin.internal.assessments;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "assessment_score_corrections")
public class AssessmentScoreCorrection {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "attempt_id", nullable = false)
    private Long attemptId;

    @Column(name = "admin_id", nullable = false)
    private Long adminId;

    @Column(name = "admin_email", nullable = false)
    private String adminEmail;

    @Column(name = "previous_score", nullable = false)
    private int previousScore;

    @Column(name = "new_score", nullable = false)
    private int newScore;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AssessmentScoreCorrection() {}
    public AssessmentScoreCorrection(Long attemptId, Long adminId, String adminEmail, int previousScore, int newScore, String reason) {
        this.attemptId = attemptId;
        this.adminId = adminId;
        this.adminEmail = adminEmail;
        this.previousScore = previousScore;
        this.newScore = newScore;
        this.reason = reason;
    }

    public Long getId() { return id; }
    public Long getAttemptId() { return attemptId; }
    public Long getAdminId() { return adminId; }
    public String getAdminEmail() { return adminEmail; }
    public int getPreviousScore() { return previousScore; }
    public int getNewScore() { return newScore; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
