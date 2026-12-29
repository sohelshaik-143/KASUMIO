package com.kasumio.evidence;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Append-only hash-chained audit service for evidence lifecycle and verification events.
 */
@Service
public class EvidenceAuditService {

    private static final String GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000";

    private final EvidenceAuditEventRepository auditEventRepository;

    public EvidenceAuditService(EvidenceAuditEventRepository auditEventRepository) {
        this.auditEventRepository = auditEventRepository;
    }

    /**
     * Appends an immutable, SHA-256 hash-chained audit event.
     */
    @Transactional
    public synchronized EvidenceAuditEvent recordEvent(
            Long subjectUserId, Long evidenceId, Long actorUserId, String actorRole,
            String eventType, String previousStatus, String newStatus, String reason, String payloadJson) {

        String subjectRef = pseudonymize("SUBJ", subjectUserId);
        String actorRef = pseudonymize("ACTOR", actorUserId);
        String prevHash = auditEventRepository.findTopByOrderByIdDesc()
                .map(EvidenceAuditEvent::getEventHash)
                .orElse(GENESIS_HASH);

        String canonical = String.join("|",
                prevHash,
                subjectRef,
                String.valueOf(evidenceId),
                actorRef,
                actorRole != null ? actorRole : "SYSTEM",
                eventType,
                previousStatus != null ? previousStatus : "",
                newStatus != null ? newStatus : "",
                reason != null ? reason : "",
                payloadJson != null ? payloadJson : "");

        String eventHash = sha256Hex(canonical);
        EvidenceAuditEvent event = new EvidenceAuditEvent(
                subjectRef, evidenceId, actorRef, actorRole != null ? actorRole : "SYSTEM",
                eventType, previousStatus, newStatus, reason, payloadJson, prevHash, eventHash);
        return auditEventRepository.save(event);
    }

    @Transactional(readOnly = true)
    public List<EvidenceAuditEvent> getHistoryForEvidence(Long evidenceId) {
        return auditEventRepository.findByEvidenceIdOrderByCreatedAtAsc(evidenceId);
    }

    /**
     * Computes SHA-256 hex digest for evidence content integrity.
     */
    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((input != null ? input : "").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private String pseudonymize(String prefix, Long id) {
        if (id == null) return prefix + ":SYSTEM";
        return sha256Hex(prefix + ":" + id).substring(0, 32);
    }
}
