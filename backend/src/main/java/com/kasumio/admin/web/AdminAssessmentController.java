package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.assessments.AssessmentScoreCorrection;
import com.kasumio.admin.internal.assessments.AssessmentScoreCorrectionRepository;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import com.kasumio.assessment.AssessmentIntegrityStatus;
import com.kasumio.assessment.AssessmentOpsPort;
import com.kasumio.assessment.AttemptStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/admin/assessments")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAssessmentController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "status", "score", "violationCount", "startedAt", "completedAt");

    private final AssessmentOpsPort assessmentOpsPort;
    private final AssessmentScoreCorrectionRepository correctionRepository;
    private final AdminAuthEvaluator authEvaluator;
    private final AdminAuditService auditService;

    public AdminAssessmentController(AssessmentOpsPort assessmentOpsPort,
                                     AssessmentScoreCorrectionRepository correctionRepository,
                                     AdminAuthEvaluator authEvaluator,
                                     AdminAuditService auditService) {
        this.assessmentOpsPort = assessmentOpsPort;
        this.correctionRepository = correctionRepository;
        this.authEvaluator = authEvaluator;
        this.auditService = auditService;
    }

    @GetMapping("/attempts")
    @PreAuthorize("@adminAuth.hasPermission('assessments.monitor')")
    public ResponseEntity<Page<AssessmentOpsPort.AttemptSummary>> listAttempts(
            @RequestParam(required = false) AttemptStatus status,
            @RequestParam(required = false) AssessmentIntegrityStatus integrityStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {

        String safeSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "id";
        Sort.Direction dir = "ASC".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(dir, safeSort));

        return ResponseEntity.ok(assessmentOpsPort.listAttempts(status, integrityStatus, pageable));
    }

    @GetMapping("/attempts/{id}")
    @PreAuthorize("@adminAuth.hasPermission('assessments.monitor')")
    public ResponseEntity<Map<String, Object>> getAttemptDetail(@PathVariable Long id) {
        AssessmentOpsPort.AttemptSummary summary = assessmentOpsPort.getAttemptDetail(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Attempt not found"));
        List<AssessmentScoreCorrection> corrections = correctionRepository.findByAttemptIdOrderByCreatedAtDesc(id);
        return ResponseEntity.ok(Map.of(
                "attempt", summary,
                "scoreCorrections", corrections
        ));
    }

    @PostMapping("/attempts/{id}/correct-score")
    @PreAuthorize("@adminAuth.hasPermission('assessments.correct')")
    @Transactional
    public ResponseEntity<AssessmentOpsPort.ScoreChange> correctScore(
            @PathVariable Long id,
            @RequestHeader(value = "X-Admin-Reauth", required = false) String reauthToken,
            @Valid @RequestBody ScoreCorrectionRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        authEvaluator.requireReauthIfMfaEnabled(actor.userId(), reauthToken);

        AssessmentOpsPort.ScoreChange change = assessmentOpsPort.correctScore(id, req.newScore());
        correctionRepository.save(new AssessmentScoreCorrection(
                id, actor.userId(), actor.email(), change.previousScore(), change.newScore(), req.reason().trim()
        ));

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "ASSESSMENT_SCORE_CORRECTED", "ASSESSMENT_ATTEMPT", String.valueOf(id), req.reason().trim(),
                Map.of("score", change.previousScore()), Map.of("score", change.newScore()), "SUCCESS", null);

        return ResponseEntity.ok(change);
    }

    public record ScoreCorrectionRequest(
            @Min(0) int newScore,
            @NotBlank @Size(min = 10, max = 1000) String reason
    ) {}
}
