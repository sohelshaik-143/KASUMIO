package com.kasumio.admin.internal.assessments;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AssessmentScoreCorrectionRepository extends JpaRepository<AssessmentScoreCorrection, Long> {
    List<AssessmentScoreCorrection> findByAttemptIdOrderByCreatedAtDesc(Long attemptId);
}
