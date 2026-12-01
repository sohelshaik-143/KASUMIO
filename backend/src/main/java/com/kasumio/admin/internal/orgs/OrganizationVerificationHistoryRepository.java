package com.kasumio.admin.internal.orgs;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OrganizationVerificationHistoryRepository extends JpaRepository<OrganizationVerificationHistory, Long> {
    List<OrganizationVerificationHistory> findByOrganizationIdOrderByCreatedAtDesc(Long organizationId);
}
