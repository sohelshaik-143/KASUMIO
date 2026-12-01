package com.kasumio.admin.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

import java.util.Optional;

/**
 * Append-only repository for AdminAuditLog.
 * Intentionally extends Spring Data Repository (not JpaRepository) and exposes no update/delete methods.
 */
public interface AdminAuditLogRepository extends Repository<AdminAuditLog, Long>, JpaSpecificationExecutor<AdminAuditLog> {
    AdminAuditLog save(AdminAuditLog log);
    Optional<AdminAuditLog> findById(Long id);
    long count();
}
