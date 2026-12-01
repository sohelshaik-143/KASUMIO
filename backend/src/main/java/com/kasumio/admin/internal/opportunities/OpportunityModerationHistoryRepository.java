package com.kasumio.admin.internal.opportunities;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OpportunityModerationHistoryRepository extends JpaRepository<OpportunityModerationHistory, Long> {
    List<OpportunityModerationHistory> findByOpportunityIdOrderByCreatedAtDesc(Long opportunityId);
}
