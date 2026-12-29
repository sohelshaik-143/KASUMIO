package com.kasumio.evidence;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Append-only, hash-chained audit event for evidence integrity and verification history.
 * Uses pseudonymous subjectRef/actorRef for DPDP Act 2023 compatibility.
 */
@Entity
@Table(name = "evidence_audit_events")
public class EvidenceAuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "subject_ref", nullable = false, length = 64)
    private String subjectRef;

    @Column(name = "evidence_id")
    private Long evidenceId;

    @Column(name = "actor_ref", nullable = false, length = 64)
    private String actorRef;

    @Column(name = "actor_role", nullable = false, length = 32)
    private String actorRole;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "previous_status", length = 64)
    private String previousStatus;

    @Column(name = "new_status", length = 64)
    private String newStatus;

    @Column(columnDefinition = "TEXT")
    private String reason;

    @Column(name = "payload_json", columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "prev_event_hash", nullable = false, length = 64)
    private String prevEventHash;

    @Column(name = "event_hash", nullable = false, length = 64)
    private String eventHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public EvidenceAuditEvent() {}

    public EvidenceAuditEvent(String subjectRef, Long evidenceId, String actorRef, String actorRole,
                              String eventType, String previousStatus, String newStatus,
                              String reason, String payloadJson, String prevEventHash, String eventHash) {
        this.subjectRef = subjectRef;
        this.evidenceId = evidenceId;
        this.actorRef = actorRef;
        this.actorRole = actorRole;
        this.eventType = eventType;
        this.previousStatus = previousStatus;
        this.newStatus = newStatus;
        this.reason = reason;
        this.payloadJson = payloadJson;
        this.prevEventHash = prevEventHash;
        this.eventHash = eventHash;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getSubjectRef() { return subjectRef; }
    public Long getEvidenceId() { return evidenceId; }
    public String getActorRef() { return actorRef; }
    public String getActorRole() { return actorRole; }
    public String getEventType() { return eventType; }
    public String getPreviousStatus() { return previousStatus; }
    public String getNewStatus() { return newStatus; }
    public String getReason() { return reason; }
    public String getPayloadJson() { return payloadJson; }
    public String getPrevEventHash() { return prevEventHash; }
    public String getEventHash() { return eventHash; }
    public Instant getCreatedAt() { return createdAt; }
}
