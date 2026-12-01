package com.kasumio.admin.internal.rbac;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AdminPermissionRepository extends JpaRepository<AdminPermission, Long> {
    Optional<AdminPermission> findByName(String name);
}
