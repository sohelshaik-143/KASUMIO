package com.kasumio.admin.internal.webauthn;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AdminWebAuthnCredentialRepository extends JpaRepository<AdminWebAuthnCredential, Long> {
    List<AdminWebAuthnCredential> findByUserId(Long userId);
    Optional<AdminWebAuthnCredential> findByCredentialIdAndUserId(String credentialId, Long userId);
    long countByUserId(Long userId);
}
