package com.kasumio.admin.audit;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Append-only administrative audit log entry.
 * No update or delete operations are permitted on this entity.
 */
@Entity
@Table(name = "admin_audit_logs")
public class AdminAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "actor_email", nullable = false)
    private String actorEmail;

    @Column(name = "actor_role", nullable = false, length = 64)
    private String actorRole;

    @Column(name = "action", nullable = false, length = 100)
    private String action;

    @Column(name = "target_type", nullable = false, length = 64)
    private String targetType;

    @Column(name = "target_id", nullable = false, length = 64)
    private String targetId;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "previous_state_json", columnDefinition = "TEXT")
    private String previousStateJson;

    @Column(name = "new_state_json", columnDefinition = "TEXT")
    private String newStateJson;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "outcome", nullable = false, length = 32)
    private String outcome = "SUCCESS";

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AdminAuditLog() {}

    public AdminAuditLog(Long actorId, String actorEmail, String actorRole, String action,
                         String targetType, String targetId, String reason,
                         String previousStateJson, String newStateJson,
                         String correlationId, String outcome, String metadataJson) {
        this.actorId = actorId;
        this.actorEmail = actorEmail;
        this.actorRole = actorRole;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.reason = reason;
        this.previousStateJson = previousStateJson;
        this.newStateJson = newStateJson;
        this.correlationId = correlationId;
        this.outcome = outcome != null ? outcome : "SUCCESS";
        this.metadataJson = metadataJson;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getActorId() { return actorId; }
    public String getActorEmail() { return actorEmail; }
    public String getActorRole() { return actorRole; }
    public String getAction() { return action; }
    public String getTargetType() { return targetType; }
    public String getTargetId() { return targetId; }
    public String getReason() { return reason; }
    public String getPreviousStateJson() { return previousStateJson; }
    public String getNewStateJson() { return newStateJson; }
    public String getCorrelationId() { return correlationId; }
    public String getOutcome() { return outcome; }
    public String getMetadataJson() { return metadataJson; }
    public Instant getCreatedAt() { return createdAt; }
}
