package com.kasumio.admin.internal.rbac;

import com.kasumio.admin.internal.settings.FeatureFlag;
import com.kasumio.admin.internal.settings.FeatureFlagRepository;
import com.kasumio.admin.internal.settings.PlatformSetting;
import com.kasumio.admin.internal.settings.PlatformSettingRepository;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserAdminPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Idempotently seeds admin roles, permissions, default feature flags, platform settings,
 * and bootstraps the initial PLATFORM_OWNER when configured or in local/test profiles.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class AdminRbacSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminRbacSeeder.class);

    public static final List<String> ALL_PERMISSIONS = List.of(
            "users.read", "users.suspend", "users.notes",
            "recruiters.verify", "opportunities.moderate", "cases.manage",
            "assessments.monitor", "assessments.correct",
            "audit.read", "audit.export",
            "roles.manage", "health.read", "flags.manage", "settings.manage"
    );

    private final AdminPermissionRepository permissionRepository;
    private final AdminRoleRepository roleRepository;
    private final AdminUserRoleRepository userRoleRepository;
    private final UserAdminPort userAdminPort;
    private final FeatureFlagRepository featureFlagRepository;
    private final PlatformSettingRepository settingRepository;
    private final Environment environment;

    public AdminRbacSeeder(AdminPermissionRepository permissionRepository,
                           AdminRoleRepository roleRepository,
                           AdminUserRoleRepository userRoleRepository,
                           UserAdminPort userAdminPort,
                           FeatureFlagRepository featureFlagRepository,
                           PlatformSettingRepository settingRepository,
                           Environment environment) {
        this.permissionRepository = permissionRepository;
        this.roleRepository = roleRepository;
        this.userRoleRepository = userRoleRepository;
        this.userAdminPort = userAdminPort;
        this.featureFlagRepository = featureFlagRepository;
        this.settingRepository = settingRepository;
        this.environment = environment;
    }

    @Override
    @Transactional
    public void run(String... args) {
        Map<String, AdminPermission> permMap = new LinkedHashMap<>();
        for (String pName : ALL_PERMISSIONS) {
            AdminPermission perm = permissionRepository.findByName(pName)
                    .orElseGet(() -> permissionRepository.save(new AdminPermission(pName, "Permission: " + pName)));
            permMap.put(pName, perm);
        }

        ensureRole("PLATFORM_OWNER", "Full platform owner with role and settings authority", ALL_PERMISSIONS, permMap);
        ensureRole("OPERATIONS_ADMIN", "Recruiter verification, opportunity moderation, and assessment monitoring",
                List.of("users.read", "users.notes", "recruiters.verify", "opportunities.moderate",
                        "assessments.monitor", "audit.read", "health.read"), permMap);
        ensureRole("TRUST_SAFETY_ADMIN", "Trust & Safety case management, user suspension, and moderation",
                List.of("users.read", "users.suspend", "users.notes", "opportunities.moderate",
                        "cases.manage", "assessments.monitor", "assessments.correct", "audit.read", "health.read"), permMap);
        ensureRole("SUPPORT_ADMIN", "Read-only user support and internal notes",
                List.of("users.read", "users.notes", "assessments.monitor", "health.read"), permMap);
        ensureRole("AUDITOR", "Read-only compliance audit and health inspection",
                List.of("users.read", "audit.read", "audit.export", "health.read", "assessments.monitor"), permMap);

        seedDefaultFlags();
        seedDefaultSettings();
        bootstrapPlatformOwner();
    }

    private void ensureRole(String roleName, String desc, List<String> permNames, Map<String, AdminPermission> permMap) {
        AdminRole role = roleRepository.findByName(roleName)
                .orElseGet(() -> new AdminRole(roleName, desc));
        Set<AdminPermission> perms = new HashSet<>();
        for (String pn : permNames) {
            if (permMap.containsKey(pn)) perms.add(permMap.get(pn));
        }
        role.setPermissions(perms);
        roleRepository.save(role);
    }

    private void seedDefaultFlags() {
        ensureFlag("admin.require_mfa", false, "Require TOTP MFA for all admin sessions");
        ensureFlag("opportunities.require_moderation", true, "Require admin approval before new opportunities are public");
        ensureFlag("assessments.external_judge_enabled", false, "Route coding submissions to external isolated code judge");
        ensureFlag("notifications.outbox_enabled", true, "Enqueue non-blocking notifications via outbox_jobs");
    }

    private void ensureFlag(String key, boolean enabled, String desc) {
        if (featureFlagRepository.findByFlagKey(key).isEmpty()) {
            featureFlagRepository.save(new FeatureFlag(key, enabled, desc, "system"));
        }
    }

    private void seedDefaultSettings() {
        ensureSetting("platform.name", "KASUMIO", "GENERAL", "Platform display name", false);
        ensureSetting("notifications.provider", "LOG_ONLY", "NOTIFICATIONS", "Active notification transport", false);
        ensureSetting("security.session_idle_minutes", "120", "SECURITY", "Admin session lifetime in minutes", false);
        ensureSetting("retention.audit_days", "365", "COMPLIANCE", "Minimum audit log retention period (days)", false);
    }

    private void ensureSetting(String key, String value, String category, String desc, boolean sensitive) {
        if (settingRepository.findBySettingKey(key).isEmpty()) {
            settingRepository.save(new PlatformSetting(key, value, category, desc, sensitive, "system"));
        }
    }

    private void bootstrapPlatformOwner() {
        if (userRoleRepository.countByRoleName("PLATFORM_OWNER") > 0) {
            return;
        }
        AdminRole ownerRole = roleRepository.findByName("PLATFORM_OWNER").orElseThrow();

        String ownerEmail = environment.getProperty("kasumio.admin.owner-email", "").trim().toLowerCase();
        if (!ownerEmail.isEmpty()) {
            Optional<User> existingOwner = userAdminPort.findByEmail(ownerEmail)
                    .filter(u -> u.getRole() == Role.ADMIN);
            if (existingOwner.isPresent()) {
                User owner = existingOwner.get();
                userRoleRepository.save(new AdminUserRole(owner.getId(), ownerRole, owner.getId()));
                log.info("Assigned PLATFORM_OWNER role to owner admin {}", owner.getEmail());
                return;
            }
        }

        String envEmail = environment.getProperty("ADMIN_BOOTSTRAP_EMAIL",
                environment.getProperty("KASUMIO_BOOTSTRAP_OWNER_EMAIL", "")).trim();
        String envPass = environment.getProperty("ADMIN_BOOTSTRAP_PASSWORD",
                environment.getProperty("KASUMIO_BOOTSTRAP_OWNER_PASSWORD", ""));
        if (!envEmail.isBlank() && envPass.length() >= 12) {
            User owner = userAdminPort.findByEmail(envEmail.toLowerCase())
                    .orElseGet(() -> userAdminPort.createAdminUser(envEmail, envPass, "Platform Owner"));
            userRoleRepository.save(new AdminUserRole(owner.getId(), ownerRole, owner.getId()));
            log.info("Bootstrapped PLATFORM_OWNER from environment for {}", owner.getEmail());
            return;
        }

        boolean isLocalOrTest = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> "local".equalsIgnoreCase(p) || "test".equalsIgnoreCase(p));
        if (isLocalOrTest) {
            userAdminPort.findByEmail("admin@kasumio.com").ifPresent(admin -> {
                if (admin.getRole() == Role.ADMIN) {
                    userRoleRepository.save(new AdminUserRole(admin.getId(), ownerRole, admin.getId()));
                    log.info("Assigned PLATFORM_OWNER role to seeded local/test admin {}", admin.getEmail());
                }
            });
        }
    }
}
