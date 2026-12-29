package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.face.AdminFaceService;
import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.admin.internal.session.AdminSessionService;
import com.kasumio.admin.internal.webauthn.WebAuthnVerificationService;
import com.kasumio.auth.AdminAuthPolicy;
import com.kasumio.auth.JwtAuthenticationFilter;
import com.kasumio.auth.JwtTokenProvider;
import com.kasumio.user.User;
import com.kasumio.user.UserAdminPort;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/admin/auth")
public class AdminAuthController {

    private final UserAdminPort userAdminPort;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final AdminAuthPolicy authPolicy;
    private final WebAuthnVerificationService webAuthnService;
    private final AdminFaceService faceService;
    private final TotpMfaService totpMfaService;
    private final AdminSessionService sessionService;
    private final AdminAuditService auditService;

    public AdminAuthController(
            UserAdminPort userAdminPort,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider tokenProvider,
            AdminAuthPolicy authPolicy,
            WebAuthnVerificationService webAuthnService,
            AdminFaceService faceService,
            TotpMfaService totpMfaService,
            AdminSessionService sessionService,
            AdminAuditService auditService) {
        this.userAdminPort = userAdminPort;
        this.passwordEncoder = passwordEncoder;
        this.tokenProvider = tokenProvider;
        this.authPolicy = authPolicy;
        this.webAuthnService = webAuthnService;
        this.faceService = faceService;
        this.totpMfaService = totpMfaService;
        this.sessionService = sessionService;
        this.auditService = auditService;
    }

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken token) {
        return ResponseEntity.ok(Map.of("token", token.getToken()));
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of(
                "adminAuthEnabled", authPolicy.isAdminAuthEnabled(),
                "faceVerificationEnabled", authPolicy.isFaceVerificationEnabled()
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> loginPasswordStep(@Valid @RequestBody AdminLoginRequest req) {
        if (!authPolicy.isAdminAuthEnabled()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator authentication is disabled");
        }
        String normalizedEmail = req.email().trim().toLowerCase();
        User user = userAdminPort.findByEmail(normalizedEmail)
                .filter(authPolicy::isOwnerAdmin)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));

        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            auditService.record(user.getId(), user.getEmail(), "PLATFORM_OWNER", "ADMIN_LOGIN_PASSWORD_FAILED",
                    "AUTH", String.valueOf(user.getId()), "Invalid password attempt", null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        boolean hasPasskey = webAuthnService.hasPasskey(user.getId());
        String preAuthToken = tokenProvider.generateAdminPreAuthToken(
                user, "PASSWORD", List.of("PASSWORD"), UUID.randomUUID().toString()
        );

        auditService.record(user.getId(), user.getEmail(), "PLATFORM_OWNER", "ADMIN_LOGIN_PASSWORD_OK",
                "AUTH", String.valueOf(user.getId()), "Password stage verified; awaiting WebAuthn", null, null, "SUCCESS", null);

        return ResponseEntity.ok(Map.of(
                "preAuthToken", preAuthToken,
                "stage", "PASSWORD",
                "nextStep", hasPasskey ? "WEBAUTHN" : "WEBAUTHN_ENROLL",
                "hasPasskey", hasPasskey,
                "faceVerificationEnabled", authPolicy.isFaceVerificationEnabled()
        ));
    }

    @PostMapping("/webauthn/register/options")
    public ResponseEntity<Map<String, Object>> webAuthnRegisterOptions(HttpServletRequest request) {
        User owner = requirePreAuthOrFullSession(request, List.of("PASSWORD"));
        if (webAuthnService.hasPasskey(owner.getId())) {
            // Adding additional passkeys requires a full active admin session
            requireFullSession(request);
        }
        return ResponseEntity.ok(webAuthnService.createRegistrationOptions(owner.getId(), owner.getEmail()));
    }

    @PostMapping("/webauthn/register/verify")
    public ResponseEntity<Map<String, Object>> webAuthnRegisterVerify(
            HttpServletRequest request,
            HttpServletResponse response,
            @Valid @RequestBody WebAuthnRegisterVerifyRequest req) {
        User owner = requirePreAuthOrFullSession(request, List.of("PASSWORD"));
        boolean firstPasskey = !webAuthnService.hasPasskey(owner.getId());
        if (!firstPasskey) {
            requireFullSession(request);
        }
        webAuthnService.completeRegistration(
                owner.getId(), owner.getEmail(),
                req.credentialId(), req.clientDataJSON(), req.authenticatorData(),
                req.publicKeySpki(), req.coseAlg(), req.label()
        );

        if (!firstPasskey) {
            return ResponseEntity.ok(Map.of("registered", true));
        }
        return finalizeOrAdvanceAfterWebAuthn(owner, response);
    }

    @PostMapping("/webauthn/options")
    public ResponseEntity<Map<String, Object>> webAuthnAuthOptions(HttpServletRequest request) {
        User owner = requirePreAuthOrFullSession(request, List.of("PASSWORD"));
        return ResponseEntity.ok(webAuthnService.createAuthenticationOptions(owner.getId()));
    }

    @PostMapping("/webauthn/verify")
    public ResponseEntity<Map<String, Object>> webAuthnVerify(
            HttpServletRequest request,
            HttpServletResponse response,
            @Valid @RequestBody WebAuthnVerifyRequest req) {
        User owner = requirePreAuthOrFullSession(request, List.of("PASSWORD"));
        webAuthnService.verifyAssertion(
                owner.getId(), owner.getEmail(),
                req.credentialId(), req.clientDataJSON(), req.authenticatorData(), req.signature()
        );
        return finalizeOrAdvanceAfterWebAuthn(owner, response);
    }

    @PostMapping("/recovery")
    public ResponseEntity<Map<String, Object>> recoveryVerify(
            HttpServletRequest request,
            HttpServletResponse response,
            @Valid @RequestBody RecoveryRequest req) {
        User owner = requirePreAuthOrFullSession(request, List.of("PASSWORD"));
        if (!totpMfaService.verifyCodeOrRecovery(owner.getId(), req.recoveryCode())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
        List<String> amr = List.of("PASSWORD", "RECOVERY");
        if (authPolicy.isFaceVerificationEnabled()) {
            String preAuth = tokenProvider.generateAdminPreAuthToken(owner, "RECOVERY", amr, UUID.randomUUID().toString());
            return ResponseEntity.ok(Map.of("preAuthToken", preAuth, "nextStep", "FACE", "faceVerificationEnabled", true));
        }
        var issued = sessionService.issueSession(owner, amr);
        response.addHeader(HttpHeaders.SET_COOKIE, issued.cookie().toString());
        return ResponseEntity.ok(Map.of("authenticated", true, "amr", amr, "role", "ADMIN"));
    }

    @PostMapping("/face/challenge")
    public ResponseEntity<Map<String, Object>> faceChallenge(HttpServletRequest request) {
        User owner = requirePreAuthWithAnySecondFactor(request);
        return ResponseEntity.ok(faceService.issueChallenge(owner.getId()));
    }

    @PostMapping("/face/verify")
    public ResponseEntity<Map<String, Object>> faceVerify(
            HttpServletRequest request,
            HttpServletResponse response,
            @Valid @RequestBody FaceVerifyRequest req) {
        User owner = requirePreAuthWithAnySecondFactor(request);
        faceService.verifyLiveChallenge(owner.getId(), owner.getEmail(), req.nonce(), req.framesBase64());
        @SuppressWarnings("unchecked")
        List<String> priorAmr = (List<String>) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_AMR);
        String secondFactor = (priorAmr != null && priorAmr.contains("RECOVERY")) ? "RECOVERY" : "WEBAUTHN";
        List<String> amr = List.of("PASSWORD", secondFactor, "FACE");
        var issued = sessionService.issueSession(owner, amr);
        response.addHeader(HttpHeaders.SET_COOKIE, issued.cookie().toString());
        return ResponseEntity.ok(Map.of(
                "authenticated", true,
                "amr", amr,
                "role", "ADMIN",
                "email", owner.getEmail()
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

    private ResponseEntity<Map<String, Object>> finalizeOrAdvanceAfterWebAuthn(User owner, HttpServletResponse response) {
        List<String> amr = List.of("PASSWORD", "WEBAUTHN");
        if (authPolicy.isFaceVerificationEnabled()) {
            String preAuth = tokenProvider.generateAdminPreAuthToken(owner, "WEBAUTHN", amr, UUID.randomUUID().toString());
            return ResponseEntity.ok(Map.of(
                    "authenticated", false,
                    "preAuthToken", preAuth,
                    "nextStep", "FACE",
                    "faceVerificationEnabled", true
            ));
        }
        var issued = sessionService.issueSession(owner, amr);
        response.addHeader(HttpHeaders.SET_COOKIE, issued.cookie().toString());
        return ResponseEntity.ok(Map.of(
                "authenticated", true,
                "amr", amr,
                "role", "ADMIN",
                "email", owner.getEmail()
        ));
    }

    private User requirePreAuthWithAnySecondFactor(HttpServletRequest request) {
        User owner = requirePreAuthOrFullSession(request, List.of("PASSWORD"));
        @SuppressWarnings("unchecked")
        List<String> amr = (List<String>) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_AMR);
        if (amr == null || (!amr.contains("WEBAUTHN") && !amr.contains("RECOVERY"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Required prior second authentication factor missing");
        }
        return owner;
    }

    private User requirePreAuthOrFullSession(HttpServletRequest request, List<String> requiredAmr) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        User owner = userAdminPort.findByEmail(auth.getName())
                .filter(authPolicy::isOwnerAdmin)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner administrator access required"));

        @SuppressWarnings("unchecked")
        List<String> amr = (List<String>) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_AMR);
        if (amr == null || !amr.containsAll(requiredAmr)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Required prior authentication factor missing");
        }
        return owner;
    }

    private void requireFullSession(HttpServletRequest request) {
        String jti = (String) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_JTI);
        @SuppressWarnings("unchecked")
        List<String> amr = (List<String>) request.getAttribute(JwtAuthenticationFilter.ATTR_ADMIN_AMR);
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        User owner = auth != null ? userAdminPort.findByEmail(auth.getName()).orElse(null) : null;
        if (owner == null || !sessionService.isSessionActive(jti, owner.getId(), amr)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active full administrator session required");
        }
    }

    public record AdminLoginRequest(@NotBlank @Email String email, @NotBlank String password) {}
    public record WebAuthnRegisterVerifyRequest(
            @NotBlank String credentialId,
            @NotBlank String clientDataJSON,
            @NotBlank String authenticatorData,
            @NotBlank String publicKeySpki,
            int coseAlg,
            String label
    ) {}
    public record WebAuthnVerifyRequest(
            @NotBlank String credentialId,
            @NotBlank String clientDataJSON,
            @NotBlank String authenticatorData,
            @NotBlank String signature
    ) {}
    public record RecoveryRequest(@NotBlank String recoveryCode) {}
    public record FaceVerifyRequest(@NotBlank String nonce, List<String> framesBase64) {}
}
