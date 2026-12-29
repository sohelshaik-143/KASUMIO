package com.kasumio.verifier.dto;

import com.kasumio.verifier.CaseStatus;
import com.kasumio.verifier.ReviewTier;
import java.time.Instant;
import java.util.List;

public record VerifierCaseDto(
        Long id,
        Long evidenceId,
        Long evidenceVersionId,
        int versionNumber,
        String evidenceTitle,
        String evidenceDescription,
        String evidenceUrl,
        String screenshotUrl,
        String sourceType,
        String commitSha,
        String sha256Hash,
        String contributionDeclaration,
        String skillName,
        List<String> skills,
        String domainTag,
        String candidateDisplay,
        ReviewTier reviewTier,
        CaseStatus status,
        String triggerReason,
        boolean coiAttested,
        Long assignedVerifierId,
        Instant createdAt,
        Instant updatedAt,
        DecisionDetail latestDecision
) {
    public record DecisionDetail(
            Long id,
            String decision,
            String verificationLevel,
            String scope,
            String limitations,
            String rationale,
            Instant decidedAt,
            Instant expiresAt
    ) {}
}
