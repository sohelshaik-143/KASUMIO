package com.kasumio.admin.internal.webauthn;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AdminAuthChallengeRepository extends JpaRepository<AdminAuthChallenge, Long> {
    Optional<AdminAuthChallenge> findByChallengeAndUserIdAndPurpose(String challenge, Long userId, String purpose);
}
