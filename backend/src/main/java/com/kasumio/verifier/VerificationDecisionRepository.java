package com.kasumio.verifier;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VerificationDecisionRepository extends JpaRepository<VerificationDecision, Long> {
    List<VerificationDecision> findByVerificationCaseIdOrderByCreatedAtDesc(Long caseId);
    Optional<VerificationDecision> findTopByVerificationCaseEvidenceIdOrderByCreatedAtDesc(Long evidenceId);
}
