package com.kasumio.verifier;

import com.kasumio.user.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface VerificationCaseRepository extends JpaRepository<VerificationCase, Long> {
    List<VerificationCase> findByStatusOrderByCreatedAtAsc(CaseStatus status);
    List<VerificationCase> findByAssignedVerifierIdOrderByUpdatedAtDesc(Long verifierId);
    List<VerificationCase> findByEvidenceIdOrderByCreatedAtDesc(Long evidenceId);
    long countByAssignedVerifierIdAndStatusIn(Long verifierId, List<CaseStatus> statuses);
    boolean existsByEvidenceIdAndAssignedVerifierId(Long evidenceId, Long verifierId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE VerificationCase vc SET vc.assignedVerifier = :verifier, vc.status = :inReview, vc.updatedAt = :now, vc.version = vc.version + 1 " +
           "WHERE vc.id = :caseId AND vc.status = :open AND vc.assignedVerifier IS NULL")
    int claimCaseAtomically(@Param("caseId") Long caseId,
                            @Param("verifier") User verifier,
                            @Param("open") CaseStatus open,
                            @Param("inReview") CaseStatus inReview,
                            @Param("now") Instant now);
}
