package com.kasumio.admin.internal.cases;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.List;

public interface SafetyCaseRepository extends JpaRepository<SafetyCase, Long>, JpaSpecificationExecutor<SafetyCase> {
    long countByStatusIn(List<String> statuses);
}
