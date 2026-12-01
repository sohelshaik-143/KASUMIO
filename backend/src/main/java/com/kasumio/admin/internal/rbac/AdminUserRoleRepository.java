package com.kasumio.admin.internal.rbac;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface AdminUserRoleRepository extends JpaRepository<AdminUserRole, Long> {
    Optional<AdminUserRole> findByUserId(Long userId);

    @Query("SELECT COUNT(aur) FROM AdminUserRole aur WHERE aur.role.name = :roleName")
    long countByRoleName(@Param("roleName") String roleName);
}
