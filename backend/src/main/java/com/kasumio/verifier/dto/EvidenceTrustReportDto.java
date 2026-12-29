package com.kasumio.verifier.dto;

import java.time.Instant;
import java.util.List;

/**
 * Generated read model (Layer 6 Evidence Trust Record).
 * Separates Integrity, Provenance, Practical Capability, and Human Review Status.
 */
public record EvidenceTrustReportDto(
        Long evidenceId,
        String skillName,
        String title,
        String evidenceUrl,
        String integrityDimension,
        String provenanceDimension,
        String capabilityDimension,
        String reviewDimension,
        String currentSha256,
        int currentVersionNumber,
        DecisionSummary latestDecision,
        List<VersionSummary> versions,
        List<DisputeSummary> disputes,
        List<AuditSummary> auditHistory
) {
    public record DecisionSummary(
            Long decisionId,
            Long evidenceVersionId,
            Integer reviewedVersionNumber,
            String decision,
            String verificationLevel,
            String scope,
            String limitations,
            String rationale,
            Instant decidedAt,
            Instant expiresAt
    ) {}

    public record VersionSummary(
            int versionNumber,
            String sourceType,
            String commitSha,
            String sha256Hash,
            String contributionDeclaration,
            boolean current,
            Instant createdAt
    ) {}

    public record DisputeSummary(
            Long id,
            String status,
            String reason,
            String resolutionNote,
            Instant createdAt,
            Instant resolvedAt
    ) {}

    public record AuditSummary(
            String eventType,
            String actorRole,
            String previousStatus,
            String newStatus,
            String reason,
            Instant createdAt
    ) {}
}
