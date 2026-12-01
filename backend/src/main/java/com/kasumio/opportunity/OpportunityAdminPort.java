package com.kasumio.opportunity;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Public module boundary for administrative opportunity moderation.
 */
@Service
public class OpportunityAdminPort {

    private final OpportunityRepository opportunityRepository;

    public OpportunityAdminPort(OpportunityRepository opportunityRepository) {
        this.opportunityRepository = opportunityRepository;
    }

    @Transactional(readOnly = true)
    public Page<Opportunity> searchOpportunities(String query, String moderationStatus, Pageable pageable) {
        Specification<Opportunity> spec = (root, cq, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("title")), pattern),
                        cb.like(cb.lower(root.get("description")), pattern)
                ));
            }
            if (moderationStatus != null && !moderationStatus.isBlank()) {
                predicates.add(cb.equal(root.get("moderationStatus"), moderationStatus.trim().toUpperCase()));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return opportunityRepository.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public Optional<Opportunity> findById(Long id) {
        return opportunityRepository.findById(id);
    }

    @Transactional
    public Opportunity save(Opportunity opportunity) {
        return opportunityRepository.save(opportunity);
    }

    @Transactional(readOnly = true)
    public long countByModerationStatus(String moderationStatus) {
        return opportunityRepository.count((root, cq, cb) ->
                cb.equal(root.get("moderationStatus"), moderationStatus));
    }

    @Transactional(readOnly = true)
    public long countByStatus(OpportunityStatus status) {
        return opportunityRepository.count((root, cq, cb) ->
                cb.equal(root.get("status"), status));
    }

    @Transactional(readOnly = true)
    public long countAll() {
        return opportunityRepository.count();
    }
}
