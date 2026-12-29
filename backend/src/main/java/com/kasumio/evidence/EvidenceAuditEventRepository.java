package com.kasumio.evidence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EvidenceAuditEventRepository extends JpaRepository<EvidenceAuditEvent, Long> {
    List<EvidenceAuditEvent> findByEvidenceIdOrderByCreatedAtAsc(Long evidenceId);
    Optional<EvidenceAuditEvent> findTopByOrderByIdDesc();
}
