package com.kasumio.verifier;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EvidenceDisputeRepository extends JpaRepository<EvidenceDispute, Long> {
    List<EvidenceDispute> findByEvidenceIdOrderByCreatedAtDesc(Long evidenceId);
    Optional<EvidenceDispute> findBySecondCaseId(Long secondCaseId);
}
