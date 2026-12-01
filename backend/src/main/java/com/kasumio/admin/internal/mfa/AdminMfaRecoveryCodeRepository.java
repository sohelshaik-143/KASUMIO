package com.kasumio.admin.internal.mfa;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AdminMfaRecoveryCodeRepository extends JpaRepository<AdminMfaRecoveryCode, Long> {
    List<AdminMfaRecoveryCode> findByUserIdAndUsedFalse(Long userId);
    void deleteByUserId(Long userId);
}
