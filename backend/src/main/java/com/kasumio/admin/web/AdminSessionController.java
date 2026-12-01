package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import com.kasumio.user.UserAdminPort;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminSessionController {

    private final AdminAuthEvaluator authEvaluator;
    private final TotpMfaService mfaService;
    private final UserAdminPort userAdminPort;
    private final AdminAuditService auditService;

    public AdminSessionController(AdminAuthEvaluator authEvaluator,
                                  TotpMfaService mfaService,
                                  UserAdminPort userAdminPort,
                                  AdminAuditService auditService) {
        this.authEvaluator = authEvaluator;
        this.mfaService = mfaService;
        this.userAdminPort = userAdminPort;
        this.auditService = auditService;
    }

    @GetMapping("/session")
    public ResponseEntity<Map<String, Object>> getSession() {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        boolean mfaEnabled = mfaService.isMfaEnabled(actor.userId());
        return ResponseEntity.ok(Map.of(
                "userId", actor.userId(),
                "email", actor.email(),
                "roleName", actor.roleName(),
                "permissions", actor.permissions(),
                "mfaEnabled", mfaEnabled
        ));
    }

    @PostMapping("/mfa/setup")
    public ResponseEntity<TotpMfaService.MfaSetupResult> initiateMfaSetup() {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        return ResponseEntity.ok(mfaService.initiateSetup(actor.userId(), actor.email()));
    }

    @PostMapping("/mfa/confirm")
    public ResponseEntity<Map<String, Object>> confirmMfaSetup(@Valid @RequestBody CodeRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        List<String> recoveryCodes = mfaService.confirmSetup(actor.userId(), actor.email(), actor.roleName(), req.code());
        return ResponseEntity.ok(Map.of("mfaEnabled", true, "recoveryCodes", recoveryCodes));
    }

    @PostMapping("/mfa/reauth")
    public ResponseEntity<Map<String, Object>> reauthenticate(@Valid @RequestBody CodeRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        if (!mfaService.isMfaEnabled(actor.userId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA must be enabled before re-authentication");
        }
        if (!mfaService.verifyCodeOrRecovery(actor.userId(), req.code())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid MFA or recovery code");
        }
        String token = mfaService.issueReauthToken(actor.userId());
        return ResponseEntity.ok(Map.of("reauthToken", token, "expiresInSeconds", 600));
    }

    @PostMapping("/session/change-password")
    @Transactional
    public ResponseEntity<Map<String, Object>> changePassword(@Valid @RequestBody ChangePasswordRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        if (mfaService.isMfaEnabled(actor.userId()) && !mfaService.verifyCodeOrRecovery(actor.userId(), req.totpCode())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid TOTP MFA code required to change password");
        }
        userAdminPort.changeAdminPassword(actor.userId(), req.currentPassword(), req.newPassword());
        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "ADMIN_PASSWORD_CHANGED", "USER", String.valueOf(actor.userId()),
                "Administrator rotated their own password", null, Map.of("sessionsRevoked", true), "SUCCESS", null);
        return ResponseEntity.ok(Map.of("updated", true, "reloginRequired", true));
    }

    public record CodeRequest(@NotBlank String code) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword, String totpCode) {}
}
