package com.kasumio.admin.internal.cases;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SafetyCaseNoteRepository extends JpaRepository<SafetyCaseNote, Long> {
    List<SafetyCaseNote> findByCaseIdOrderByCreatedAtDesc(Long caseId);
}
