package com.kasumio.verifier;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VerifierProfileRepository extends JpaRepository<VerifierProfile, Long> {
    Optional<VerifierProfile> findByUserId(Long userId);
    List<VerifierProfile> findByActiveTrue();
}
