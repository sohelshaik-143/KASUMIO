package com.kasumio.organization;

import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Public module boundary for administrative organization and recruiter verification operations.
 */
@Service
public class OrganizationAdminPort {

    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;

    public OrganizationAdminPort(OrganizationRepository organizationRepository, UserRepository userRepository) {
        this.organizationRepository = organizationRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Page<Organization> searchOrganizations(String query, String verificationStatus, Pageable pageable) {
        Specification<Organization> spec = (root, cq, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(root.get("website")), pattern)
                ));
            }
            if (verificationStatus != null && !verificationStatus.isBlank()) {
                predicates.add(cb.equal(root.get("verificationStatus"), verificationStatus.trim().toUpperCase()));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return organizationRepository.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public Optional<Organization> findById(Long id) {
        return organizationRepository.findById(id);
    }

    @Transactional
    public Organization save(Organization org) {
        return organizationRepository.save(org);
    }

    @Transactional
    public int activateRecruitersForOrganization(Long organizationId) {
        List<User> recruiters = userRepository.findAll((root, cq, cb) -> cb.and(
                cb.equal(root.get("organization").get("id"), organizationId),
                cb.equal(root.get("role"), Role.RECRUITER),
                cb.equal(root.get("status"), UserStatus.PENDING)
        ));
        for (User recruiter : recruiters) {
            recruiter.setStatus(UserStatus.ACTIVE);
            userRepository.save(recruiter);
        }
        return recruiters.size();
    }

    @Transactional(readOnly = true)
    public long countByVerificationStatus(String verificationStatus) {
        return organizationRepository.count((root, cq, cb) ->
                cb.equal(root.get("verificationStatus"), verificationStatus));
    }

    @Transactional(readOnly = true)
    public long countAll() {
        return organizationRepository.count();
    }
}
