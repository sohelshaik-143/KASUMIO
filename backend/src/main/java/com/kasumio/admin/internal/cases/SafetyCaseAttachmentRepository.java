package com.kasumio.admin.internal.cases;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SafetyCaseAttachmentRepository extends JpaRepository<SafetyCaseAttachment, Long> {
    List<SafetyCaseAttachment> findByCaseIdOrderByCreatedAtDesc(Long caseId);
}
