package com.kasumio.verifier;

import com.kasumio.common.SecurityUtils;
import com.kasumio.evidence.*;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import com.kasumio.verifier.dto.EvidenceTrustReportDto;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Generates the Layer 6 Evidence Trust Record read model per claim.
 */
@Service
public class EvidenceTrustReportService {

    private final EvidenceRepository evidenceRepository;
    private final EvidenceVersionRepository versionRepository;
    private final VerificationCaseRepository caseRepository;
    private final VerificationDecisionRepository decisionRepository;
    private final EvidenceDisputeRepository disputeRepository;
    private final EvidenceAuditService auditService;
    private final VerificationRequestRepository verificationRequestRepository;
    private final UserRepository userRepository;

    public EvidenceTrustReportService(EvidenceRepository evidenceRepository,
                                      EvidenceVersionRepository versionRepository,
                                      VerificationCaseRepository caseRepository,
                                      VerificationDecisionRepository decisionRepository,
                                      EvidenceDisputeRepository disputeRepository,
                                      EvidenceAuditService auditService,
                                      VerificationRequestRepository verificationRequestRepository,
                                      UserRepository userRepository) {
        this.evidenceRepository = evidenceRepository;
        this.versionRepository = versionRepository;
        this.caseRepository = caseRepository;
        this.decisionRepository = decisionRepository;
        this.disputeRepository = disputeRepository;
        this.auditService = auditService;
        this.verificationRequestRepository = verificationRequestRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public EvidenceTrustReportDto getTrustReport(Long evidenceId) {
        User currentUser = SecurityUtils.getCurrentUser(userRepository);
        Evidence evidence = evidenceRepository.findById(evidenceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found"));

        authorizeViewer(currentUser, evidence);

        List<EvidenceVersion> versions = versionRepository.findByEvidenceIdOrderByVersionNumberDesc(evidenceId);
        EvidenceVersion currentVer = versions.stream().filter(EvidenceVersion::isCurrent).findFirst().orElse(null);

        Optional<VerificationDecision> latestDecisionOpt = decisionRepository
                .findTopByVerificationCaseEvidenceIdOrderByCreatedAtDesc(evidenceId);

        List<VerificationCase> cases = caseRepository.findByEvidenceIdOrderByCreatedAtDesc(evidenceId);
        List<EvidenceDispute> disputes = disputeRepository.findByEvidenceIdOrderByCreatedAtDesc(evidenceId);
        List<EvidenceAuditEvent> auditEvents = auditService.getHistoryForEvidence(evidenceId);

        String integrityDim = currentVer != null ? "HASH_RECORDED" : "UNHASHED_LEGACY";
        String provenanceDim = (currentVer != null && currentVer.getContributionDeclaration() != null && !currentVer.getContributionDeclaration().isBlank())
                ? "CONTRIBUTION_DECLARED"
                : "SELF_DECLARED";
        String capabilityDim = (latestDecisionOpt.isPresent()
                && latestDecisionOpt.get().getDecision() == VerifierDecisionType.VERIFIED
                && isDecisionForCurrentVersion(latestDecisionOpt.get(), currentVer))
                ? "DEMONSTRATED_IN_SCOPE"
                : "NOT_ASSESSED_BY_VERIFIER";
        String reviewDim = resolveReviewDimension(cases, latestDecisionOpt.orElse(null), currentVer, disputes);

        EvidenceTrustReportDto.DecisionSummary decisionSummary = latestDecisionOpt.map(d ->
                new EvidenceTrustReportDto.DecisionSummary(
                        d.getId(),
                        d.getEvidenceVersion() != null ? d.getEvidenceVersion().getId() : null,
                        d.getEvidenceVersion() != null ? d.getEvidenceVersion().getVersionNumber() : null,
                        d.getDecision().name(), d.getVerificationLevel(),
                        d.getScope(), d.getLimitations(), d.getRationale(),
                        d.getCreatedAt(), d.getExpiresAt()))
                .orElse(null);

        return new EvidenceTrustReportDto(
                evidence.getId(),
                evidence.getSkill().getName(),
                evidence.getTitle(),
                evidence.getEvidenceUrl(),
                integrityDim,
                provenanceDim,
                capabilityDim,
                reviewDim,
                currentVer != null ? currentVer.getSha256Hash() : null,
                currentVer != null ? currentVer.getVersionNumber() : 0,
                decisionSummary,
                versions.stream().map(v -> new EvidenceTrustReportDto.VersionSummary(
                        v.getVersionNumber(), v.getSourceType().name(), v.getCommitSha(),
                        v.getSha256Hash(), v.getContributionDeclaration(), v.isCurrent(), v.getCreatedAt())).toList(),
                disputes.stream().map(d -> new EvidenceTrustReportDto.DisputeSummary(
                        d.getId(), d.getStatus().name(), d.getReason(),
                        d.getResolutionNote(), d.getCreatedAt(), d.getResolvedAt())).toList(),
                auditEvents.stream().map(a -> new EvidenceTrustReportDto.AuditSummary(
                        a.getEventType(), a.getActorRole(), a.getPreviousStatus(),
                        a.getNewStatus(), a.getReason(), a.getCreatedAt())).toList()
        );
    }

    private void authorizeViewer(User user, Evidence evidence) {
        if (user.getRole() == Role.ADMIN) return;
        if (user.getRole() == Role.STUDENT) {
            if (!evidence.getStudent().getUser().getId().equals(user.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to another student's trust report");
            }
            return;
        }
        if (user.getRole() == Role.VERIFIER) {
            if (!caseRepository.existsByEvidenceIdAndAssignedVerifierId(evidence.getId(), user.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verifier is not assigned to this evidence");
            }
            return;
        }
        if (user.getRole() == Role.RECRUITER) {
            if (user.getStatus() != UserStatus.ACTIVE || user.getOrganization() == null || !user.getOrganization().isApproved()
                    || !verificationRequestRepository.existsByEvidenceIdAndOrganizationId(evidence.getId(), user.getOrganization().getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Recruiter is not authorized to view this trust report");
            }
            return;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Unauthorized role");
    }

    private boolean isDecisionForCurrentVersion(VerificationDecision decision, EvidenceVersion currentVer) {
        if (decision == null || currentVer == null || decision.getEvidenceVersion() == null) {
            return false;
        }
        return decision.getEvidenceVersion().getId().equals(currentVer.getId());
    }

    private String resolveReviewDimension(List<VerificationCase> cases, VerificationDecision latest,
                                          EvidenceVersion currentVer, List<EvidenceDispute> disputes) {
        if (disputes.stream().anyMatch(d -> d.getStatus() == DisputeStatus.OPEN || d.getStatus() == DisputeStatus.ASSIGNED)) {
            return "DISPUTED";
        }
        if (latest != null) {
            if (!isDecisionForCurrentVersion(latest, currentVer)) {
                return "STALE_NEW_VERSION";
            }
            if (latest.getDecision() == VerifierDecisionType.VERIFIED
                    && latest.getExpiresAt() != null && Instant.now().isAfter(latest.getExpiresAt())) {
                return "EXPIRED_OR_STALE";
            }
            return latest.getDecision().name();
        }
        if (cases.stream().anyMatch(c -> c.getStatus() == CaseStatus.OPEN || c.getStatus() == CaseStatus.IN_REVIEW)) {
            return "PENDING_REVIEW";
        }
        return "SELF_REPORTED";
    }
}
