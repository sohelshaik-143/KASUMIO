package com.kasumio.evidence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EvidenceVersionRepository extends JpaRepository<EvidenceVersion, Long> {
    List<EvidenceVersion> findByEvidenceIdOrderByVersionNumberDesc(Long evidenceId);
    Optional<EvidenceVersion> findByEvidenceIdAndCurrentTrue(Long evidenceId);
}
