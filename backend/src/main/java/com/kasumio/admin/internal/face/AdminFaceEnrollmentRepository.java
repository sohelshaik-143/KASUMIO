package com.kasumio.admin.internal.face;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AdminFaceEnrollmentRepository extends JpaRepository<AdminFaceEnrollment, Long> {
    Optional<AdminFaceEnrollment> findByUserId(Long userId);
    void deleteByUserId(Long userId);
}
