package com.kasumio.verifier;

import com.kasumio.user.User;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Qualification, domain specialization, and conflict-of-interest profile for a VERIFIER user.
 */
@Entity
@Table(name = "verifier_profiles")
public class VerifierProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(name = "domain_specializations", nullable = false, length = 512)
    private String domainSpecializations;

    @Column(name = "qualification_summary", columnDefinition = "TEXT")
    private String qualificationSummary;

    @Column(name = "coi_organizations", length = 512)
    private String coiOrganizations;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "max_concurrent_cases", nullable = false)
    private int maxConcurrentCases = 10;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public VerifierProfile() {}

    public VerifierProfile(User user, String domainSpecializations, String qualificationSummary, String coiOrganizations) {
        this.user = user;
        this.domainSpecializations = domainSpecializations;
        this.qualificationSummary = qualificationSummary;
        this.coiOrganizations = coiOrganizations;
        this.active = true;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public Set<String> getDomainSet() {
        if (domainSpecializations == null || domainSpecializations.isBlank()) return Set.of();
        return Arrays.stream(domainSpecializations.split(","))
                .map(String::trim)
                .map(String::toUpperCase)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    public boolean supportsDomain(String domainTag) {
        if (domainTag == null || domainTag.isBlank()) return false;
        Set<String> domains = getDomainSet();
        return domains.contains("ALL") || domains.contains(domainTag.trim().toUpperCase());
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getDomainSpecializations() { return domainSpecializations; }
    public void setDomainSpecializations(String domainSpecializations) { this.domainSpecializations = domainSpecializations; }
    public String getQualificationSummary() { return qualificationSummary; }
    public void setQualificationSummary(String qualificationSummary) { this.qualificationSummary = qualificationSummary; }
    public String getCoiOrganizations() { return coiOrganizations; }
    public void setCoiOrganizations(String coiOrganizations) { this.coiOrganizations = coiOrganizations; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public int getMaxConcurrentCases() { return maxConcurrentCases; }
    public void setMaxConcurrentCases(int maxConcurrentCases) { this.maxConcurrentCases = maxConcurrentCases; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
