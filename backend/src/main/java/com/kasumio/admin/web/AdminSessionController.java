package com.kasumio.admin.web;

import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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

    public AdminSessionController(AdminAuthEvaluator authEvaluator, TotpMfaService mfaService) {
        this.authEvaluator = authEvaluator;
        this.mfaService = mfaService;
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

    public record CodeRequest(@NotBlank String code) {}
}
