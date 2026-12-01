package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.admin.internal.rbac.*;
import com.kasumio.admin.internal.users.AdminUserNote;
import com.kasumio.admin.internal.users.AdminUserNoteRepository;
import com.kasumio.admin.web.dto.AdminActionRequest;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserAdminPort;
import com.kasumio.user.UserStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "email", "createdAt", "status", "role");

    private final UserAdminPort userAdminPort;
    private final AdminUserNoteRepository noteRepository;
    private final AdminUserRoleRepository userRoleRepository;
    private final AdminRoleRepository roleRepository;
    private final AdminAuthEvaluator authEvaluator;
    private final AdminAuditService auditService;
    private final OutboxService outboxService;

    public AdminUserController(UserAdminPort userAdminPort,
                               AdminUserNoteRepository noteRepository,
                               AdminUserRoleRepository userRoleRepository,
                               AdminRoleRepository roleRepository,
                               AdminAuthEvaluator authEvaluator,
                               AdminAuditService auditService,
                               OutboxService outboxService) {
        this.userAdminPort = userAdminPort;
        this.noteRepository = noteRepository;
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.authEvaluator = authEvaluator;
        this.auditService = auditService;
        this.outboxService = outboxService;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('users.read')")
    public ResponseEntity<Page<Map<String, Object>>> listUsers(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {

        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        String safeSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "createdAt";
        Sort.Direction dir = "ASC".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(dir, safeSort));

        boolean maskPrivate = "SUPPORT_ADMIN".equals(actor.roleName());
        Page<Map<String, Object>> result = userAdminPort.searchUsers(query, role, status, pageable)
                .map(u -> toUserDto(u, maskPrivate));
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@adminAuth.hasPermission('users.read')")
    public ResponseEntity<Map<String, Object>> getUserDetail(@PathVariable Long id) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        User user = userAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        boolean maskPrivate = "SUPPORT_ADMIN".equals(actor.roleName());

        Map<String, Object> detail = new LinkedHashMap<>(toUserDto(user, maskPrivate));
        detail.put("notes", noteRepository.findByUserIdOrderByCreatedAtDesc(id).stream().map(n -> Map.of(
                "id", n.getId(),
                "authorEmail", n.getAuthorEmail(),
                "note", n.getNote(),
                "createdAt", n.getCreatedAt()
        )).toList());
        return ResponseEntity.ok(detail);
    }

    @PostMapping("/{id}/suspend")
    @PreAuthorize("@adminAuth.hasPermission('users.suspend')")
    @Transactional
    public ResponseEntity<Map<String, Object>> suspendUser(@PathVariable Long id, @Valid @RequestBody AdminActionRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        if (actor.userId().equals(id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Administrators cannot suspend their own account");
        }
        User user = userAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        checkOptimisticVersion(req.getExpectedVersion(), user.getVersion());

        String prevStatus = user.getStatus().name();
        user.setStatus(UserStatus.SUSPENDED);
        user.incrementTokenVersion();
        user = userAdminPort.save(user);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "USER_SUSPENDED", "USER", String.valueOf(id), req.getReason(),
                Map.of("status", prevStatus), Map.of("status", "SUSPENDED"), "SUCCESS", null);

        outboxService.enqueue("USER_STATUS_NOTIFICATION",
                "suspend:" + id + ":" + user.getTokenVersion(),
                Map.of("userId", id, "email", user.getEmail(), "newStatus", "SUSPENDED"));

        return ResponseEntity.ok(toUserDto(user, false));
    }

    @PostMapping("/{id}/reactivate")
    @PreAuthorize("@adminAuth.hasPermission('users.suspend')")
    @Transactional
    public ResponseEntity<Map<String, Object>> reactivateUser(@PathVariable Long id, @Valid @RequestBody AdminActionRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        User user = userAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        checkOptimisticVersion(req.getExpectedVersion(), user.getVersion());

        String prevStatus = user.getStatus().name();
        user.setStatus(UserStatus.ACTIVE);
        user.incrementTokenVersion();
        user = userAdminPort.save(user);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "USER_REACTIVATED", "USER", String.valueOf(id), req.getReason(),
                Map.of("status", prevStatus), Map.of("status", "ACTIVE"), "SUCCESS", null);

        outboxService.enqueue("USER_STATUS_NOTIFICATION",
                "reactivate:" + id + ":" + user.getTokenVersion(),
                Map.of("userId", id, "email", user.getEmail(), "newStatus", "ACTIVE"));

        return ResponseEntity.ok(toUserDto(user, false));
    }

    @PostMapping("/{id}/notes")
    @PreAuthorize("@adminAuth.hasPermission('users.notes')")
    @Transactional
    public ResponseEntity<Map<String, Object>> addNote(@PathVariable Long id, @Valid @RequestBody NoteRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        userAdminPort.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        AdminUserNote saved = noteRepository.save(new AdminUserNote(id, actor.userId(), actor.email(), req.note().trim()));
        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "USER_NOTE_ADDED", "USER", String.valueOf(id), "Internal admin note added",
                null, Map.of("noteId", saved.getId()), "SUCCESS", null);

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "id", saved.getId(),
                "authorEmail", saved.getAuthorEmail(),
                "note", saved.getNote(),
                "createdAt", saved.getCreatedAt()
        ));
    }

    @PostMapping("/{id}/admin-role")
    @PreAuthorize("@adminAuth.hasPermission('roles.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> assignAdminRole(
            @PathVariable Long id,
            @RequestHeader(value = "X-Admin-Reauth", required = false) String reauthToken,
            @Valid @RequestBody RoleAssignRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        authEvaluator.requireReauthIfMfaEnabled(actor.userId(), reauthToken);

        User target = userAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (target.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admin roles can only be assigned to ADMIN accounts");
        }

        AdminRole newRole = roleRepository.findByName(req.adminRoleName().trim().toUpperCase())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown admin role"));

        Optional<AdminUserRole> existing = userRoleRepository.findByUserId(id);
        String prevRole = existing.map(aur -> aur.getRole().getName()).orElse("NONE");
        if ("PLATFORM_OWNER".equals(prevRole) && !"PLATFORM_OWNER".equals(newRole.getName())) {
            if (userRoleRepository.countByRoleName("PLATFORM_OWNER") <= 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot remove the last PLATFORM_OWNER");
            }
        }

        AdminUserRole assignment = existing.orElseGet(() -> new AdminUserRole(id, newRole, actor.userId()));
        assignment.setRole(newRole);
        assignment.setAssignedBy(actor.userId());
        userRoleRepository.save(assignment);

        target.incrementTokenVersion();
        userAdminPort.save(target);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "ADMIN_ROLE_ASSIGNED", "USER", String.valueOf(id), req.reason(),
                Map.of("adminRole", prevRole), Map.of("adminRole", newRole.getName()), "SUCCESS", null);

        return ResponseEntity.ok(Map.of("userId", id, "adminRole", newRole.getName()));
    }

    private void checkOptimisticVersion(Long expected, Long actual) {
        if (expected != null && actual != null && !expected.equals(actual)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Record was modified by another administrator. Please refresh and retry.");
        }
    }

    private Map<String, Object> toUserDto(User u, boolean maskPrivate) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("email", maskPrivate ? maskEmail(u.getEmail()) : u.getEmail());
        m.put("fullName", u.getFullName());
        m.put("role", u.getRole().name());
        m.put("status", u.getStatus().name());
        m.put("version", u.getVersion());
        m.put("organizationName", u.getOrganization() != null ? u.getOrganization().getName() : null);
        m.put("organizationStatus", u.getOrganization() != null ? u.getOrganization().getVerificationStatus() : null);
        m.put("adminRole", u.getRole() == Role.ADMIN
                ? userRoleRepository.findByUserId(u.getId()).map(aur -> aur.getRole().getName()).orElse(null)
                : null);
        m.put("createdAt", u.getCreatedAt());
        return m;
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        String[] parts = email.split("@", 2);
        String local = parts[0];
        String maskedLocal = local.length() <= 2 ? "**" : local.substring(0, 2) + "***";
        return maskedLocal + "@" + parts[1];
    }

    public record NoteRequest(@NotBlank @Size(min = 3, max = 1000) String note) {}
    public record RoleAssignRequest(@NotBlank String adminRoleName, @NotBlank @Size(min = 10, max = 1000) String reason) {}
}
