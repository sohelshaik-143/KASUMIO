package com.kasumio.assessment;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Public module boundary for administrative assessment operations monitoring and permissioned score correction.
 */
@Service
public class AssessmentOpsPort {

    private final AssessmentAttemptRepository attemptRepository;

    public AssessmentOpsPort(AssessmentAttemptRepository attemptRepository) {
        this.attemptRepository = attemptRepository;
    }

    @Transactional(readOnly = true)
    public Page<AttemptSummary> listAttempts(AttemptStatus status, AssessmentIntegrityStatus integrityStatus, Pageable pageable) {
        Specification<AssessmentAttempt> spec = (root, cq, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (integrityStatus != null) {
                predicates.add(cb.equal(root.get("integrityStatus"), integrityStatus));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return attemptRepository.findAll(spec, pageable).map(this::toSummary);
    }

    @Transactional(readOnly = true)
    public Optional<AttemptSummary> getAttemptDetail(Long attemptId) {
        return attemptRepository.findById(attemptId).map(this::toSummary);
    }

    @Transactional
    public ScoreChange correctScore(Long attemptId, int newScore) {
        AssessmentAttempt attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new IllegalArgumentException("Assessment attempt not found: " + attemptId));
        if (newScore < 0 || newScore > attempt.getMaxScore()) {
            throw new IllegalArgumentException("New score must be between 0 and " + attempt.getMaxScore());
        }
        int previous = attempt.getScore();
        attempt.setScore(newScore);
        attemptRepository.save(attempt);
        return new ScoreChange(attemptId, previous, newScore, attempt.getMaxScore());
    }

    @Transactional(readOnly = true)
    public long countTotalAttempts() {
        return attemptRepository.count();
    }

    @Transactional(readOnly = true)
    public long countFlaggedAttempts() {
        return attemptRepository.count((root, cq, cb) ->
                cb.notEqual(root.get("integrityStatus"), AssessmentIntegrityStatus.NORMAL));
    }

    private AttemptSummary toSummary(AssessmentAttempt a) {
        String assessmentTitle = a.getAssessment() != null ? a.getAssessment().getTitle() : "Assessment";
        String opportunityTitle = (a.getAssessment() != null && a.getAssessment().getOpportunity() != null)
                ? a.getAssessment().getOpportunity().getTitle() : null;
        String creatorEmail = (a.getAssessment() != null && a.getAssessment().getOpportunity() != null && a.getAssessment().getOpportunity().getRecruiter() != null)
                ? a.getAssessment().getOpportunity().getRecruiter().getEmail() : null;
        String studentEmail = (a.getStudent() != null && a.getStudent().getUser() != null)
                ? a.getStudent().getUser().getEmail() : null;

        return new AttemptSummary(
                a.getId(),
                a.getAssessment() != null ? a.getAssessment().getId() : null,
                assessmentTitle,
                opportunityTitle,
                creatorEmail,
                studentEmail,
                a.getStatus().name(),
                a.getScore(),
                a.getMaxScore(),
                a.getIntegrityStatus() != null ? a.getIntegrityStatus().name() : "NORMAL",
                a.getViolationCount(),
                a.getIntegrityEventsJson(),
                Boolean.TRUE.equals(a.getOverturnedByRecruiter()),
                a.getStartedAt(),
                a.getCompletedAt()
        );
    }

    public record AttemptSummary(
            Long id, Long assessmentId, String assessmentTitle, String opportunityTitle,
            String creatorEmail, String studentEmail, String status, int score, int maxScore,
            String integrityStatus, int violationCount, String integrityEventsJson,
            boolean overturnedByRecruiter, Instant startedAt, Instant completedAt
    ) {}

    public record ScoreChange(Long attemptId, int previousScore, int newScore, int maxScore) {}
}
