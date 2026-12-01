package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.rbac.*;
import com.kasumio.admin.internal.settings.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/admin/settings")
@PreAuthorize("hasRole('ADMIN')")
public class AdminSettingsController {

    private final AdminRoleRepository roleRepository;
    private final AdminPermissionRepository permissionRepository;
    private final FeatureFlagRepository flagRepository;
    private final PlatformSettingRepository settingRepository;
    private final AdminAuthEvaluator authEvaluator;
    private final AdminAuditService auditService;

    public AdminSettingsController(AdminRoleRepository roleRepository,
                                   AdminPermissionRepository permissionRepository,
                                   FeatureFlagRepository flagRepository,
                                   PlatformSettingRepository settingRepository,
                                   AdminAuthEvaluator authEvaluator,
                                   AdminAuditService auditService) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.flagRepository = flagRepository;
        this.settingRepository = settingRepository;
        this.authEvaluator = authEvaluator;
        this.auditService = auditService;
    }

    @GetMapping("/roles")
    @PreAuthorize("@adminAuth.hasPermission('roles.manage')")
    public ResponseEntity<Map<String, Object>> listRolesAndPermissions() {
        List<Map<String, Object>> roles = roleRepository.findAll().stream().map(r -> Map.<String, Object>of(
                "id", r.getId(),
                "name", r.getName(),
                "description", r.getDescription() != null ? r.getDescription() : "",
                "permissions", r.getPermissions().stream().map(AdminPermission::getName).sorted().toList()
        )).toList();
        List<String> allPermissions = permissionRepository.findAll().stream().map(AdminPermission::getName).sorted().toList();
        return ResponseEntity.ok(Map.of("roles", roles, "allPermissions", allPermissions));
    }

    @PutMapping("/roles/{roleName}/permissions")
    @PreAuthorize("@adminAuth.hasPermission('roles.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> updateRolePermissions(
            @PathVariable String roleName,
            @RequestHeader(value = "X-Admin-Reauth", required = false) String reauthToken,
            @Valid @RequestBody UpdateRolePermissionsRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        authEvaluator.requireReauthIfMfaEnabled(actor.userId(), reauthToken);

        AdminRole role = roleRepository.findByName(roleName.trim().toUpperCase())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found"));
        if ("PLATFORM_OWNER".equals(role.getName()) && !req.permissions().contains("roles.manage")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PLATFORM_OWNER must retain roles.manage permission");
        }

        List<String> prevPerms = role.getPermissions().stream().map(AdminPermission::getName).sorted().toList();
        Set<AdminPermission> nextPerms = new HashSet<>();
        for (String pName : req.permissions()) {
            AdminPermission p = permissionRepository.findByName(pName)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown permission: " + pName));
            nextPerms.add(p);
        }
        role.setPermissions(nextPerms);
        roleRepository.save(role);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "ROLE_PERMISSIONS_UPDATED", "ADMIN_ROLE", role.getName(), req.reason().trim(),
                Map.of("permissions", prevPerms), Map.of("permissions", req.permissions()), "SUCCESS", null);

        return ResponseEntity.ok(Map.of("role", role.getName(), "permissions", req.permissions()));
    }

    @GetMapping("/flags")
    @PreAuthorize("@adminAuth.hasPermission('flags.manage') or @adminAuth.hasPermission('settings.manage') or @adminAuth.hasPermission('health.read')")
    public ResponseEntity<List<Map<String, Object>>> listFlags() {
        return ResponseEntity.ok(flagRepository.findAll().stream().map(f -> Map.<String, Object>of(
                "flagKey", f.getFlagKey(),
                "enabled", f.isEnabled(),
                "description", f.getDescription() != null ? f.getDescription() : "",
                "updatedBy", f.getUpdatedBy() != null ? f.getUpdatedBy() : "",
                "updatedAt", f.getUpdatedAt()
        )).toList());
    }

    @PutMapping("/flags/{key}")
    @PreAuthorize("@adminAuth.hasPermission('flags.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> updateFlag(
            @PathVariable String key,
            @RequestHeader(value = "X-Admin-Reauth", required = false) String reauthToken,
            @Valid @RequestBody UpdateFlagRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        authEvaluator.requireReauthIfMfaEnabled(actor.userId(), reauthToken);

        FeatureFlag flag = flagRepository.findByFlagKey(key)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Feature flag not found"));
        boolean prev = flag.isEnabled();
        flag.setEnabled(req.enabled());
        flag.setUpdatedBy(actor.email());
        flag.setUpdatedAt(Instant.now());
        flagRepository.save(flag);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "FEATURE_FLAG_UPDATED", "FEATURE_FLAG", key, req.reason().trim(),
                Map.of("enabled", prev), Map.of("enabled", req.enabled()), "SUCCESS", null);

        return ResponseEntity.ok(Map.of("flagKey", flag.getFlagKey(), "enabled", flag.isEnabled()));
    }

    @GetMapping("/config")
    @PreAuthorize("@adminAuth.hasPermission('settings.manage')")
    public ResponseEntity<List<Map<String, Object>>> listSettings() {
        return ResponseEntity.ok(settingRepository.findAll().stream().map(s -> Map.<String, Object>of(
                "settingKey", s.getSettingKey(),
                "settingValue", s.isSensitive() ? "***MASKED***" : s.getSettingValue(),
                "category", s.getCategory(),
                "description", s.getDescription() != null ? s.getDescription() : "",
                "sensitive", s.isSensitive(),
                "updatedBy", s.getUpdatedBy() != null ? s.getUpdatedBy() : "",
                "updatedAt", s.getUpdatedAt()
        )).toList());
    }

    @PutMapping("/config/{key}")
    @PreAuthorize("@adminAuth.hasPermission('settings.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> updateSetting(
            @PathVariable String key,
            @RequestHeader(value = "X-Admin-Reauth", required = false) String reauthToken,
            @Valid @RequestBody UpdateSettingRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        authEvaluator.requireReauthIfMfaEnabled(actor.userId(), reauthToken);

        PlatformSetting setting = settingRepository.findBySettingKey(key)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Setting not found"));
        String prev = setting.isSensitive() ? "***MASKED***" : setting.getSettingValue();
        setting.setSettingValue(req.settingValue().trim());
        setting.setUpdatedBy(actor.email());
        setting.setUpdatedAt(Instant.now());
        settingRepository.save(setting);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "PLATFORM_SETTING_UPDATED", "PLATFORM_SETTING", key, req.reason().trim(),
                Map.of("value", prev),
                Map.of("value", setting.isSensitive() ? "***MASKED***" : setting.getSettingValue()),
                "SUCCESS", null);

        return ResponseEntity.ok(Map.of("settingKey", setting.getSettingKey(), "updated", true));
    }

    public record UpdateRolePermissionsRequest(
            @NotNull List<String> permissions,
            @NotBlank @Size(min = 10, max = 1000) String reason
    ) {}

    public record UpdateFlagRequest(
            @NotNull Boolean enabled,
            @NotBlank @Size(min = 10, max = 1000) String reason
    ) {}

    public record UpdateSettingRequest(
            @NotBlank @Size(max = 2000) String settingValue,
            @NotBlank @Size(min = 10, max = 1000) String reason
    ) {}
}
