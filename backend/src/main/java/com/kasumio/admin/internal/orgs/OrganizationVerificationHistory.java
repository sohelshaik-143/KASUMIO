package com.kasumio.admin.internal.orgs;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "organization_verification_history")
public class OrganizationVerificationHistory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "from_status", nullable = false, length = 50)
    private String fromStatus;

    @Column(name = "to_status", nullable = false, length = 50)
    private String toStatus;

    @Column(name = "reviewer_id")
    private Long reviewerId;

    @Column(name = "reviewer_email")
    private String reviewerEmail;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public OrganizationVerificationHistory() {}
    public OrganizationVerificationHistory(Long organizationId, String fromStatus, String toStatus,
                                           Long reviewerId, String reviewerEmail, String reason) {
        this.organizationId = organizationId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.reviewerId = reviewerId;
        this.reviewerEmail = reviewerEmail;
        this.reason = reason;
    }

    public Long getId() { return id; }
    public Long getOrganizationId() { return organizationId; }
    public String getFromStatus() { return fromStatus; }
    public String getToStatus() { return toStatus; }
    public Long getReviewerId() { return reviewerId; }
    public String getReviewerEmail() { return reviewerEmail; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
