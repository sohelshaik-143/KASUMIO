package com.kasumio.verifier;

import com.kasumio.common.SecurityUtils;
import com.kasumio.evidence.*;
import com.kasumio.student.Student;
import com.kasumio.student.StudentRepository;
import com.kasumio.user.UserRepository;
import com.kasumio.verifier.dto.DisputeRequest;
import com.kasumio.verifier.dto.EvidenceTrustReportDto;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@Service
public class DisputeService {

    private final EvidenceDisputeRepository disputeRepository;
    private final VerificationCaseRepository caseRepository;
    private final EvidenceRepository evidenceRepository;
    private final EvidenceVersionRepository versionRepository;
    private final StudentRepository studentRepository;
    private final UserRepository userRepository;
    private final EvidenceAuditService auditService;

    public DisputeService(EvidenceDisputeRepository disputeRepository,
                          VerificationCaseRepository caseRepository,
                          EvidenceRepository evidenceRepository,
                          EvidenceVersionRepository versionRepository,
                          StudentRepository studentRepository,
                          UserRepository userRepository,
                          EvidenceAuditService auditService) {
        this.disputeRepository = disputeRepository;
        this.caseRepository = caseRepository;
        this.evidenceRepository = evidenceRepository;
        this.versionRepository = versionRepository;
        this.studentRepository = studentRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    /**
     * Candidate challenges a verification decision; routes to a SECOND_REVIEW case excluding the original verifier.
     */
    @Transactional
    public EvidenceTrustReportDto.DisputeSummary openDispute(Long evidenceId, DisputeRequest req) {
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);
        Evidence evidence = evidenceRepository.findByIdAndStudent(evidenceId, student)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found or access denied"));

        List<VerificationCase> cases = caseRepository.findByEvidenceIdOrderByCreatedAtDesc(evidenceId);
        VerificationCase latestCase = cases.stream()
                .filter(c -> c.getStatus() == CaseStatus.DECIDED || c.getStatus() == CaseStatus.NEEDS_MORE_EVIDENCE)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "No decided verification case found to dispute"));

        boolean alreadyOpen = disputeRepository.findByEvidenceIdOrderByCreatedAtDesc(evidenceId).stream()
                .anyMatch(d -> d.getStatus() == DisputeStatus.OPEN || d.getStatus() == DisputeStatus.ASSIGNED);
        if (alreadyOpen) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An open dispute already exists for this evidence");
        }

        EvidenceVersion version = versionRepository.findByEvidenceIdAndCurrentTrue(evidenceId)
                .orElse(latestCase.getEvidenceVersion());

        Long originalVerifierId = latestCase.getAssignedVerifier() != null
                ? latestCase.getAssignedVerifier().getId()
                : null;

        EvidenceDispute dispute = disputeRepository.save(
                new EvidenceDispute(latestCase, evidence, student, originalVerifierId, req.getReason().trim()));

        VerificationCase secondCase = caseRepository.save(new VerificationCase(
                evidence, version, student, latestCase.getDomainTag(),
                ReviewTier.SECOND_REVIEW, "Candidate dispute #" + dispute.getId()));

        dispute.setSecondCaseId(secondCase.getId());
        disputeRepository.save(dispute);

        latestCase.setStatus(CaseStatus.DISPUTED);
        latestCase.setUpdatedAt(Instant.now());
        caseRepository.save(latestCase);

        auditService.recordEvent(
                student.getUser().getId(), evidenceId, student.getUser().getId(), "STUDENT",
                "DISPUTE_OPENED", "DECIDED", "DISPUTED",
                req.getReason().trim(), "{\"disputeId\":" + dispute.getId() + ",\"secondCaseId\":" + secondCase.getId() + "}");

        return new EvidenceTrustReportDto.DisputeSummary(
                dispute.getId(), dispute.getStatus().name(), dispute.getReason(),
                dispute.getResolutionNote(), dispute.getCreatedAt(), dispute.getResolvedAt());
    }
}
