package com.kasumio.verifier;

import com.kasumio.common.SecurityUtils;
import com.kasumio.evidence.*;
import com.kasumio.student.Student;
import com.kasumio.student.StudentRepository;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.verifier.dto.VerifierCaseDto;
import com.kasumio.verifier.dto.VerifierDecisionRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class VerifierCaseService {

    private final VerificationCaseRepository caseRepository;
    private final VerifierProfileRepository profileRepository;
    private final VerificationDecisionRepository decisionRepository;
    private final EvidenceRepository evidenceRepository;
    private final EvidenceVersionRepository versionRepository;
    private final EvidenceDisputeRepository disputeRepository;
    private final StudentRepository studentRepository;
    private final UserRepository userRepository;
    private final EvidenceAuditService auditService;

    @Value("${kasumio.trust.verification-ttl-days:365}")
    private int verificationTtlDays;

    public VerifierCaseService(VerificationCaseRepository caseRepository,
                               VerifierProfileRepository profileRepository,
                               VerificationDecisionRepository decisionRepository,
                               EvidenceRepository evidenceRepository,
                               EvidenceVersionRepository versionRepository,
                               EvidenceDisputeRepository disputeRepository,
                               StudentRepository studentRepository,
                               UserRepository userRepository,
                               EvidenceAuditService auditService) {
        this.caseRepository = caseRepository;
        this.profileRepository = profileRepository;
        this.decisionRepository = decisionRepository;
        this.evidenceRepository = evidenceRepository;
        this.versionRepository = versionRepository;
        this.disputeRepository = disputeRepository;
        this.studentRepository = studentRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    /**
     * Candidate requests independent human verification for their evidence.
     */
    @Transactional
    public VerifierCaseDto requestIndependentReview(Long evidenceId, String triggerReason) {
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);
        Evidence evidence = evidenceRepository.findByIdAndStudent(evidenceId, student)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found or access denied"));

        EvidenceVersion version = versionRepository.findByEvidenceIdAndCurrentTrue(evidenceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Evidence has no recorded version"));

        List<VerificationCase> existingCases = caseRepository.findByEvidenceIdOrderByCreatedAtDesc(evidenceId);
        for (VerificationCase existing : existingCases) {
            if (existing.getStatus() == CaseStatus.OPEN || existing.getStatus() == CaseStatus.IN_REVIEW) {
                if (existing.getEvidenceVersion() != null && existing.getEvidenceVersion().getId().equals(version.getId())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "An active verification case already exists for this evidence version");
                }
                // Supersede stale active case on an older version
                existing.setStatus(CaseStatus.NEEDS_MORE_EVIDENCE);
                existing.setUpdatedAt(Instant.now());
                caseRepository.save(existing);
            }
        }

        String domainTag = evidence.getSkill().getCategory() != null
                ? evidence.getSkill().getCategory().toUpperCase()
                : "GENERAL";

        VerificationCase vc = caseRepository.save(new VerificationCase(
                evidence, version, student, domainTag, ReviewTier.INITIAL,
                triggerReason != null && !triggerReason.isBlank() ? triggerReason : "Candidate requested independent L3 review"));

        auditService.recordEvent(
                student.getUser().getId(), evidenceId, student.getUser().getId(), "STUDENT",
                "VERIFICATION_CASE_OPENED", "SELF_REPORTED", "PENDING_REVIEW",
                vc.getTriggerReason(), "{\"caseId\":" + vc.getId() + "}");

        return mapToDto(vc, false);
    }

    /**
     * Lists cases assigned to the current verifier plus eligible domain-matched open queue cases.
     */
    @Transactional(readOnly = true)
    public List<VerifierCaseDto> listCasesForCurrentVerifier() {
        User verifier = SecurityUtils.getCurrentUser(userRepository);
        VerifierProfile profile = requireActiveVerifierProfile(verifier);

        List<VerificationCase> assigned = caseRepository.findByAssignedVerifierIdOrderByUpdatedAtDesc(verifier.getId());
        List<VerificationCase> openQueue = caseRepository.findByStatusOrderByCreatedAtAsc(CaseStatus.OPEN).stream()
                .filter(c -> profile.supportsDomain(c.getDomainTag()))
                .filter(c -> !hasConflictOfInterest(verifier, profile, c))
                .toList();

        List<VerifierCaseDto> result = new ArrayList<>();
        assigned.forEach(c -> result.add(mapToDto(c, true)));
        openQueue.forEach(c -> result.add(mapToDto(c, false)));
        return result;
    }

    @Transactional(readOnly = true)
    public VerifierCaseDto getCaseDetail(Long caseId) {
        User verifier = SecurityUtils.getCurrentUser(userRepository);
        VerifierProfile profile = requireActiveVerifierProfile(verifier);
        VerificationCase vc = caseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Verification case not found"));

        boolean isAssigned = vc.getAssignedVerifier() != null && vc.getAssignedVerifier().getId().equals(verifier.getId());
        if (!isAssigned && (vc.getStatus() != CaseStatus.OPEN || !profile.supportsDomain(vc.getDomainTag()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Case is outside your authorized queue or domain");
        }
        if (hasConflictOfInterest(verifier, profile, vc)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Conflict of interest prevents access to this case");
        }
        return mapToDto(vc, isAssigned);
    }

    @Transactional
    public VerifierCaseDto claimCase(Long caseId) {
        User verifier = SecurityUtils.getCurrentUser(userRepository);
        VerifierProfile profile = requireActiveVerifierProfile(verifier);
        VerificationCase vc = caseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Verification case not found"));

        if (vc.getStatus() != CaseStatus.OPEN || vc.getAssignedVerifier() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case is already assigned or closed");
        }
        if (!profile.supportsDomain(vc.getDomainTag())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verifier is not qualified for domain: " + vc.getDomainTag());
        }
        if (hasConflictOfInterest(verifier, profile, vc)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Conflict of interest: cannot claim this case");
        }
        long activeCount = caseRepository.countByAssignedVerifierIdAndStatusIn(
                verifier.getId(), List.of(CaseStatus.IN_REVIEW, CaseStatus.OPEN));
        if (activeCount >= profile.getMaxConcurrentCases()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Verifier concurrent case limit reached");
        }

        int updated = caseRepository.claimCaseAtomically(
                caseId, verifier, CaseStatus.OPEN, CaseStatus.IN_REVIEW, Instant.now());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case was already claimed or is no longer open");
        }
        vc = caseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Verification case not found"));

        auditService.recordEvent(
                vc.getStudent().getUser().getId(), vc.getEvidence().getId(),
                verifier.getId(), "VERIFIER", "CASE_CLAIMED", "OPEN", "IN_REVIEW",
                "Verifier claimed case #" + vc.getId(), null);

        return mapToDto(vc, true);
    }

    @Transactional
    public VerifierCaseDto submitDecision(Long caseId, VerifierDecisionRequest req) {
        User verifier = SecurityUtils.getCurrentUser(userRepository);
        VerifierProfile profile = requireActiveVerifierProfile(verifier);
        VerificationCase vc = caseRepository.findById(caseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Verification case not found"));

        if (vc.getAssignedVerifier() == null || !vc.getAssignedVerifier().getId().equals(verifier.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the assigned verifier may decide this case");
        }
        if (vc.getStatus() != CaseStatus.IN_REVIEW) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case is not in IN_REVIEW state");
        }
        if (vc.getEvidenceVersion() == null || !vc.getEvidenceVersion().isCurrent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Evidence was updated after this case was opened; cannot decide a stale version");
        }
        if (hasConflictOfInterest(verifier, profile, vc)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Conflict of interest detected");
        }

        Instant expiresAt = req.getDecision() == VerifierDecisionType.VERIFIED
                ? Instant.now().plus(verificationTtlDays, ChronoUnit.DAYS)
                : null;

        VerificationDecision decision = new VerificationDecision(
                vc, vc.getEvidenceVersion(), verifier, req.getDecision(),
                req.getScope().trim(), req.getLimitations().trim(), req.getRationale().trim(), expiresAt);
        decisionRepository.save(decision);

        vc.setCoiAttested(true);
        CaseStatus nextStatus = switch (req.getDecision()) {
            case VERIFIED, NOT_ESTABLISHED -> CaseStatus.DECIDED;
            case NEEDS_MORE_EVIDENCE -> CaseStatus.NEEDS_MORE_EVIDENCE;
            case ESCALATED -> CaseStatus.ESCALATED;
        };
        vc.setStatus(nextStatus);
        vc.setUpdatedAt(Instant.now());
        caseRepository.save(vc);

        if (vc.getReviewTier() == ReviewTier.SECOND_REVIEW) {
            disputeRepository.findBySecondCaseId(vc.getId()).ifPresent(dispute -> {
                dispute.setStatus(DisputeStatus.RESOLVED);
                dispute.setResolutionNote(req.getDecision().name() + ": " + req.getRationale().trim());
                dispute.setResolvedAt(Instant.now());
                disputeRepository.save(dispute);
            });
        }

        auditService.recordEvent(
                vc.getStudent().getUser().getId(), vc.getEvidence().getId(),
                verifier.getId(), "VERIFIER", "DECISION_RECORDED", "IN_REVIEW", req.getDecision().name(),
                req.getRationale().trim(), "{\"caseId\":" + vc.getId() + ",\"decisionId\":" + decision.getId() + "}");

        return mapToDto(vc, true);
    }

    private VerifierProfile requireActiveVerifierProfile(User user) {
        if (user.getRole() != Role.VERIFIER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "VERIFIER role required");
        }
        VerifierProfile profile = profileRepository.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Verifier profile is not configured"));
        if (!profile.isActive()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verifier profile is inactive");
        }
        return profile;
    }

    private boolean hasConflictOfInterest(User verifier, VerifierProfile profile, VerificationCase vc) {
        if (vc.getStudent() != null && vc.getStudent().getUser() != null
                && vc.getStudent().getUser().getId().equals(verifier.getId())) {
            return true;
        }
        if (vc.getReviewTier() == ReviewTier.SECOND_REVIEW) {
            return disputeRepository.findBySecondCaseId(vc.getId())
                    .map(d -> Objects.equals(d.getOriginalVerifierId(), verifier.getId()))
                    .orElse(false);
        }
        return false;
    }

    private VerifierCaseDto mapToDto(VerificationCase vc, boolean revealCandidate) {
        Evidence ev = vc.getEvidence();
        EvidenceVersion ver = vc.getEvidenceVersion();
        String candidateDisplay = revealCandidate && vc.getStudent() != null
                ? vc.getStudent().getFullName()
                : "Candidate #" + (vc.getStudent() != null ? vc.getStudent().getId() : "N/A");
        String screenshotKey = ver.getScreenshotKey() != null && !ver.getScreenshotKey().isBlank()
                ? ver.getScreenshotKey()
                : ev.getScreenshotKey();
        String screenshotUrl = screenshotKey != null && !screenshotKey.isBlank()
                ? "/api/evidence/screenshots/" + screenshotKey
                : null;
        List<String> skillNames = ev.getSkills() != null && !ev.getSkills().isEmpty()
                ? ev.getSkills().stream().map(com.kasumio.skill.Skill::getName).toList()
                : List.of(ev.getSkill().getName());
        VerifierCaseDto.DecisionDetail latestDecision = decisionRepository
                .findTopByVerificationCaseEvidenceIdOrderByCreatedAtDesc(ev.getId())
                .filter(d -> d.getVerificationCase() != null && d.getVerificationCase().getId().equals(vc.getId()))
                .map(d -> new VerifierCaseDto.DecisionDetail(
                        d.getId(),
                        d.getDecision().name(),
                        d.getVerificationLevel(),
                        d.getScope(),
                        d.getLimitations(),
                        d.getRationale(),
                        d.getCreatedAt(),
                        d.getExpiresAt()))
                .orElse(null);

        return new VerifierCaseDto(
                vc.getId(), ev.getId(), ver.getId(), ver.getVersionNumber(),
                ver.getTitle(), ver.getDescription(), ver.getEvidenceUrl(),
                screenshotUrl,
                ver.getSourceType().name(), ver.getCommitSha(), ver.getSha256Hash(),
                ver.getContributionDeclaration(), ev.getSkill().getName(), skillNames, vc.getDomainTag(),
                candidateDisplay, vc.getReviewTier(), vc.getStatus(), vc.getTriggerReason(),
                vc.isCoiAttested(),
                vc.getAssignedVerifier() != null ? vc.getAssignedVerifier().getId() : null,
                vc.getCreatedAt(), vc.getUpdatedAt(),
                latestDecision);
    }
}
