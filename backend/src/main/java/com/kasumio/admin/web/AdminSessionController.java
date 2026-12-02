package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.face.AdminFaceService;
import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import com.kasumio.admin.internal.session.AdminSessionService;
import com.kasumio.admin.internal.webauthn.WebAuthnVerificationService;
import com.kasumio.auth.AdminAuthPolicy;
import com.kasumio.auth.JwtAuthenticationFilter;
import com.kasumio.user.User;
import com.kasumio.user.UserAdminPort;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN') and @adminAuth.isAuthorizedAdminSession()")
public class AdminSessionController {

    private final AdminAuthEvaluator authEvaluator;
    private final TotpMfaService mfaService;
    private final UserAdminPort userAdminPort;
    private final AdminAuditService auditService;
    private final AdminSessionService sessionService;
    private final WebAuthnVerificationService webAuthnService;
    private final AdminFaceService faceService;
    private final AdminAuthPolicy authPolicy;

    public AdminSessionController(AdminAuthEvaluator authEvaluator,
                                  TotpMfaService mfaService,
                                  UserAdminPort userAdminPort,
                                  AdminAuditService auditService,
                                  AdminSessionService sessionService,
                                  WebAuthnVerificationService webAuthnService,
                                  AdminFaceService faceService,
                                  AdminAuthPolicy authPolicy) {
        this.authEvaluator = authEvaluator;
        this.mfaService = mfaService;
        this.userAdminPort = userAdminPort;
        this.auditService = auditService;
        this.sessionService = sessionService;
        this.webAuthnService = webAuthnService;
        this.faceService = faceService;
        this.authPolicy = authPolicy;
    }

    @GetMapping("/session")
    public ResponseEntity<Map<String, Object>> getSession(HttpServletRequest request, HttpServletResponse response) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        String jti = (String) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_JTI);
        User admin = userAdminPort.findById(actor.userId()).orElseThrow();
        ResponseCookie renewed = sessionService.renewIfEligible(jti, admin);
        if (renewed != null) {
            response.addHeader(HttpHeaders.SET_COOKIE, renewed.toString());
        }
        boolean mfaEnabled = mfaService.isMfaEnabled(actor.userId());
        return ResponseEntity.ok(Map.of(
                "userId", actor.userId(),
                "email", actor.email(),
                "roleName", actor.roleName(),
                "permissions", actor.permissions(),
                "mfaEnabled", mfaEnabled,
                "passkeyCount", webAuthnService.listPasskeys(actor.userId()).size(),
                "faceVerificationEnabled", authPolicy.isFaceVerificationEnabled(),
                "faceEnrolled", faceService.isEnrolled(actor.userId())
        ));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest request, HttpServletResponse response) {
        String jti = (String) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_JTI);
        if (jti != null) {
            sessionService.revokeByJti(jti, "Administrator logout");
        }
        response.addHeader(HttpHeaders.SET_COOKIE, sessionService.buildLogoutCookie().toString());
        return ResponseEntity.ok(Map.of("loggedOut", true));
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
    public ResponseEntity<Map<String, Object>> changePassword(
            @Valid @RequestBody ChangePasswordRequest req,
            HttpServletResponse response) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        if (mfaService.isMfaEnabled(actor.userId()) && !mfaService.verifyCodeOrRecovery(actor.userId(), req.totpCode())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid TOTP MFA code required to change password");
        }
        userAdminPort.changeAdminPassword(actor.userId(), req.currentPassword(), req.newPassword());
        sessionService.revokeAllForUser(actor.userId(), "Admin password changed");
        response.addHeader(HttpHeaders.SET_COOKIE, sessionService.buildLogoutCookie().toString());
        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "ADMIN_PASSWORD_CHANGED", "USER", String.valueOf(actor.userId()),
                "Administrator rotated their own password", null, Map.of("sessionsRevoked", true), "SUCCESS", null);
        return ResponseEntity.ok(Map.of("updated", true, "reloginRequired", true));
    }

    @GetMapping("/passkeys")
    public ResponseEntity<List<Map<String, Object>>> listPasskeys() {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        var list = webAuthnService.listPasskeys(actor.userId()).stream()
                .map(c -> Map.<String, Object>of(
                        "id", c.getId(),
                        "label", c.getLabel() != null ? c.getLabel() : "Passkey",
                        "algorithm", c.getAlgorithm(),
                        "createdAt", c.getCreatedAt(),
                        "lastUsedAt", c.getLastUsedAt() != null ? c.getLastUsedAt() : ""
                ))
                .toList();
        return ResponseEntity.ok(list);
    }

    @DeleteMapping("/passkeys/{id}")
    public ResponseEntity<Map<String, Object>> deletePasskey(@PathVariable Long id) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        webAuthnService.deletePasskey(actor.userId(), actor.email(), id);
        return ResponseEntity.ok(Map.of("deleted", true));
    }

    @PostMapping("/face/enroll")
    public ResponseEntity<Map<String, Object>> enrollFace(@Valid @RequestBody FaceEnrollRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        webAuthnService.verifyAssertion(
                actor.userId(), actor.email(),
                req.credentialId(), req.clientDataJSON(), req.authenticatorData(), req.signature()
        );
        faceService.enrollEmbedding(actor.userId(), actor.email(), req.embeddingJson(), req.consentGranted(), req.consentVersion());
        return ResponseEntity.ok(Map.of("enrolled", true));
    }

    @DeleteMapping("/face/enrollment")
    public ResponseEntity<Map<String, Object>> deleteFaceEnrollment() {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        faceService.deleteEnrollment(actor.userId(), actor.email());
        return ResponseEntity.ok(Map.of("deleted", true));
    }

    public record CodeRequest(@NotBlank String code) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword, String totpCode) {}
    public record FaceEnrollRequest(
            @NotBlank String embeddingJson,
            boolean consentGranted,
            String consentVersion,
            @NotBlank String credentialId,
            @NotBlank String clientDataJSON,
            @NotBlank String authenticatorData,
            @NotBlank String signature
    ) {}
}
