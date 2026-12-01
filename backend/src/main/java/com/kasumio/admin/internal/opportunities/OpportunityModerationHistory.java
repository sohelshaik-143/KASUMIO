package com.kasumio.admin.internal.opportunities;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "opportunity_moderation_history")
public class OpportunityModerationHistory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "opportunity_id", nullable = false)
    private Long opportunityId;

    @Column(name = "from_status", nullable = false, length = 50)
    private String fromStatus;

    @Column(name = "to_status", nullable = false, length = 50)
    private String toStatus;

    @Column(name = "moderator_id")
    private Long moderatorId;

    @Column(name = "moderator_email")
    private String moderatorEmail;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public OpportunityModerationHistory() {}
    public OpportunityModerationHistory(Long opportunityId, String fromStatus, String toStatus,
                                        Long moderatorId, String moderatorEmail, String reason) {
        this.opportunityId = opportunityId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.moderatorId = moderatorId;
        this.moderatorEmail = moderatorEmail;
        this.reason = reason;
    }

    public Long getId() { return id; }
    public Long getOpportunityId() { return opportunityId; }
    public String getFromStatus() { return fromStatus; }
    public String getToStatus() { return toStatus; }
    public Long getModeratorId() { return moderatorId; }
    public String getModeratorEmail() { return moderatorEmail; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
