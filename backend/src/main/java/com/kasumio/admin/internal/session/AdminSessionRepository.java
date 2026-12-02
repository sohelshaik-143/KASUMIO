package com.kasumio.admin.internal.session;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AdminSessionRepository extends JpaRepository<AdminSession, Long> {
    Optional<AdminSession> findByJti(String jti);
    List<AdminSession> findByUserIdAndRevokedFalse(Long userId);
}
