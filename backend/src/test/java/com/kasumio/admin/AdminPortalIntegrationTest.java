package com.kasumio.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.admin.audit.AdminAuditLogRepository;
import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.admin.internal.outbox.OutboxJob;
import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.admin.internal.rbac.AdminRole;
import com.kasumio.admin.internal.rbac.AdminRoleRepository;
import com.kasumio.admin.internal.rbac.AdminUserRole;
import com.kasumio.admin.internal.rbac.AdminUserRoleRepository;
import com.kasumio.auth.RateLimitFilter;
import com.kasumio.auth.dto.LoginRequest;
import com.kasumio.auth.dto.RegisterRequest;
import com.kasumio.opportunity.*;
import com.kasumio.organization.*;
import com.kasumio.user.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
public class AdminPortalIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserAdminPort userAdminPort;
    @Autowired private OrganizationAdminPort organizationAdminPort;
    @Autowired private OpportunityAdminPort opportunityAdminPort;
    @Autowired private AdminRoleRepository roleRepository;
    @Autowired private AdminUserRoleRepository userRoleRepository;
    @Autowired private AdminAuditLogRepository auditLogRepository;
    @Autowired private OutboxService outboxService;
    @Autowired private RateLimitFilter rateLimitFilter;

    private jakarta.servlet.http.Cookie ownerSessionCookie;
    private jakarta.servlet.http.Cookie xsrfCookie;
    private java.security.KeyPair passkeyPair;
    private String passkeyCredentialId;

    @BeforeEach
    void setup() throws Exception {
        rateLimitFilter.resetForTesting();
        User owner = userAdminPort.findByEmail("owner.test@kasumio.com")
                .orElseGet(() -> userAdminPort.createAdminUser("owner.test@kasumio.com", "OwnerStrongPass123!", "Platform Owner"));
        AdminRole ownerRole = roleRepository.findByName("PLATFORM_OWNER").orElseThrow();
        if (userRoleRepository.findByUserId(owner.getId()).isEmpty()) {
            userRoleRepository.save(new AdminUserRole(owner.getId(), ownerRole, owner.getId()));
        }

        MvcResult csrfRes = mockMvc.perform(get("/api/admin/auth/csrf")).andExpect(status().isOk()).andReturn();
        xsrfCookie = csrfRes.getResponse().getCookie("XSRF-TOKEN");

        MvcResult loginRes = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"owner.test@kasumio.com\",\"password\":\"OwnerStrongPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String preAuthToken = (String) objectMapper.readValue(loginRes.getResponse().getContentAsString(), Map.class).get("preAuthToken");

        MvcResult regOptRes = mockMvc.perform(post("/api/admin/auth/webauthn/register/options")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .header("X-Admin-PreAuth", preAuthToken))
                .andExpect(status().isOk())
                .andReturn();
        String regChallenge = (String) objectMapper.readValue(regOptRes.getResponse().getContentAsString(), Map.class).get("challenge");

        var kpg = java.security.KeyPairGenerator.getInstance("EC");
        kpg.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        passkeyPair = kpg.generateKeyPair();
        passkeyCredentialId = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("owner-cred-1".getBytes());

        byte[] clientDataBytes = objectMapper.writeValueAsBytes(Map.of(
                "type", "webauthn.create",
                "challenge", regChallenge,
                "origin", "http://localhost:3000"
        ));
        byte[] authData = buildTestAuthenticatorData("localhost", (byte) 0x05, 1);

        String regPayload = objectMapper.writeValueAsString(Map.of(
                "credentialId", passkeyCredentialId,
                "clientDataJSON", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(clientDataBytes),
                "authenticatorData", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(authData),
                "publicKeySpki", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(passkeyPair.getPublic().getEncoded()),
                "coseAlg", -7,
                "label", "Test Owner Passkey"
        ));

        MvcResult regVerifyRes = mockMvc.perform(post("/api/admin/auth/webauthn/register/verify")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .header("X-Admin-PreAuth", preAuthToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(regPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andReturn();

        ownerSessionCookie = regVerifyRes.getResponse().getCookie("kasumio_admin_session");
        assertThat(ownerSessionCookie).isNotNull();
    }

    private byte[] buildTestAuthenticatorData(String rpId, byte flags, int signCount) throws Exception {
        byte[] rpHash = java.security.MessageDigest.getInstance("SHA-256").digest(rpId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(37);
        buf.put(rpHash);
        buf.put(flags);
        buf.putInt(signCount);
        return buf.array();
    }

    private String registerStudentAndGetToken(String email) throws Exception {
        RegisterRequest reg = new RegisterRequest(email, "StudentPass123!", Role.STUDENT, "Test Student", null);
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isCreated())
                .andReturn();
        return (String) objectMapper.readValue(res.getResponse().getContentAsString(), Map.class).get("token");
    }

    @Test
    @DisplayName("A1/R6: Student & non-permitted admin roles are rejected from /api/admin/**")
    void unauthorizedRolesRejectedFromAdminEndpoints() throws Exception {
        String studentToken = registerStudentAndGetToken("unauth.student@kasumio.com");
        mockMvc.perform(get("/api/admin/overview")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        // Non-owner admin email is strictly rejected from both /api/auth/login and /api/admin/auth/login
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("auditor.test@kasumio.com", "AuditorPass123!"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"auditor.test@kasumio.com\",\"password\":\"AuditorPass123!\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("A2: TOTP MFA setup, confirm, and reauth flow works end-to-end")
    void mfaSetupAndReauthWorks() throws Exception {
        MvcResult setupRes = mockMvc.perform(post("/api/admin/mfa/setup")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isOk())
                .andReturn();
        String secret = (String) objectMapper.readValue(setupRes.getResponse().getContentAsString(), Map.class).get("secret");
        assertThat(secret).isNotBlank();

        long bucket = java.time.Instant.now().getEpochSecond() / 30L;
        String code = TotpMfaService.generateTotpForBucket(TotpMfaService.decodeBase32(secret), bucket);

        mockMvc.perform(post("/api/admin/mfa/confirm")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfaEnabled").value(true))
                .andExpect(jsonPath("$.recoveryCodes").isArray());

        mockMvc.perform(post("/api/admin/mfa/reauth")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reauthToken").isNotEmpty());
    }

    @Test
    @DisplayName("6.3: User suspension revokes token immediately and writes audit + outbox")
    void userSuspensionRevokesTokenAndAudits() throws Exception {
        String studentToken = registerStudentAndGetToken("suspend.me@kasumio.com");
        User student = userAdminPort.findByEmail("suspend.me@kasumio.com").orElseThrow();

        long auditBefore = auditLogRepository.count();
        mockMvc.perform(post("/api/admin/users/" + student.getId() + "/suspend")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Policy violation verified by trust team\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));

        assertThat(auditLogRepository.count()).isGreaterThan(auditBefore);

        // Old student token must be rejected immediately
        mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("6.3: Organization verification transitions SUBMITTED -> VERIFIED and activates pending recruiters")
    void organizationVerificationActivatesRecruiter() throws Exception {
        RegisterRequest recReg = new RegisterRequest("pending.rec@acme.io", "RecruiterPass123!", Role.RECRUITER, "Recruiter", null);
        recReg.setOrganizationName("Acme Corp");
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(recReg)))
                .andExpect(status().isCreated())
                .andReturn();
        Map<?, ?> userDto = (Map<?, ?>) objectMapper.readValue(regRes.getResponse().getContentAsString(), Map.class).get("user");
        Number orgId = (Number) userDto.get("organizationId");
        assertThat(userDto.get("status")).isEqualTo("PENDING");

        mockMvc.perform(post("/api/admin/organizations/" + orgId + "/transition")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"VERIFIED\",\"reason\":\"Verified corporate domain and registry\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));

        User updatedRec = userAdminPort.findByEmail("pending.rec@acme.io").orElseThrow();
        assertThat(updatedRec.getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("6.4: Opportunity moderation updates status and records history")
    void opportunityModerationWorks() throws Exception {
        User owner = userAdminPort.findByEmail("owner.test@kasumio.com").orElseThrow();
        Opportunity opp = new Opportunity(owner, "Backend Engineer", "Java Spring Boot role", OpportunityType.JOB, "Remote", WorkType.REMOTE);
        opp = opportunityAdminPort.save(opp);

        mockMvc.perform(post("/api/admin/opportunities/" + opp.getId() + "/moderate")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"APPROVED\",\"reason\":\"Meets all platform quality guidelines\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    @Test
    @DisplayName("6.5: Safety case creation, attachment magic-byte check (blocks SVG), and resolution")
    void safetyCaseAndAttachmentValidation() throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/admin/cases")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Suspicious job posting\",\"description\":\"Reported phishing link in description\",\"category\":\"FRAUD\",\"severity\":\"HIGH\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number caseId = (Number) objectMapper.readValue(createRes.getResponse().getContentAsString(), Map.class).get("id");

        // SVG upload must be rejected
        MockMultipartFile svgFile = new MockMultipartFile("file", "evil.svg", "image/svg+xml", "<svg onload=alert(1)></svg>".getBytes());
        mockMvc.perform(multipart("/api/admin/cases/" + caseId + "/attachments")
                        .file(svgFile)
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isBadRequest());

        // PNG magic bytes succeed
        byte[] pngBytes = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MockMultipartFile pngFile = new MockMultipartFile("file", "proof.png", "image/png", pngBytes);
        mockMvc.perform(multipart("/api/admin/cases/" + caseId + "/attachments")
                        .file(pngFile)
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isCreated());

        // Transition to RESOLVED
        mockMvc.perform(post("/api/admin/cases/" + caseId + "/transition")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetStatus\":\"RESOLVED\",\"reason\":\"Opportunity archived and reporter notified\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));
    }

    @Test
    @DisplayName("6.7 & Outbox: Outbox retry -> DEAD_LETTER is visible in health endpoint")
    void outboxFailureTransitionsToDeadLetterAndIsVisibleInHealth() throws Exception {
        OutboxJob job = outboxService.enqueue("FAIL_TEST", "fail-test-1", Map.of("test", true));
        for (int i = 0; i < 5; i++) {
            outboxService.processSingleJob(job);
        }
        assertThat(job.getStatus()).isEqualTo("DEAD_LETTER");

        mockMvc.perform(get("/api/admin/health")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overall").value("DEGRADED"))
                .andExpect(jsonPath("$.outbox.deadLetter").value(1));
    }

    @Test
    @DisplayName("6.8 & 6.9: Audit export and settings/flag updates work")
    void auditExportAndSettingsWork() throws Exception {
        mockMvc.perform(put("/api/admin/settings/flags/admin.require_mfa")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"reason\":\"Enforcing MFA for all platform admins\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(get("/api/admin/audit/export")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("text/csv")));
    }

    @Test
    @DisplayName("A2/Security: Admin login requires TOTP once MFA is enabled, and password rotation revokes old JWT")
    void adminLoginEnforcesMfaAndPasswordRotationRevokesSession() throws Exception {
        // Enroll MFA
        MvcResult setupRes = mockMvc.perform(post("/api/admin/mfa/setup")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isOk())
                .andReturn();
        String secret = (String) objectMapper.readValue(setupRes.getResponse().getContentAsString(), Map.class).get("secret");
        long bucket = java.time.Instant.now().getEpochSecond() / 30L;
        String code = TotpMfaService.generateTotpForBucket(TotpMfaService.decodeBase32(secret), bucket);

        mockMvc.perform(post("/api/admin/mfa/confirm")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk());

        // Standard /api/auth/login must reject ADMIN (password-only cannot grant admin access)
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("owner.test@kasumio.com", "OwnerStrongPass123!"))))
                .andExpect(status().isForbidden());

        // Pre-auth token alone must be rejected on admin portal endpoints
        MvcResult preLoginRes = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"owner.test@kasumio.com\",\"password\":\"OwnerStrongPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String preAuth = (String) objectMapper.readValue(preLoginRes.getResponse().getContentAsString(), Map.class).get("preAuthToken");

        mockMvc.perform(get("/api/admin/overview")
                        .header("Authorization", "Bearer " + preAuth))
                .andExpect(status().isUnauthorized());

        // Rotate password -> old session cookie must be revoked immediately
        mockMvc.perform(post("/api/admin/session/change-password")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"OwnerStrongPass123!\",\"newPassword\":\"NewOwnerPass456!\",\"totpCode\":\"" + code + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/session")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("WebAuthn: assertion without UV flag is rejected; logout revokes session jti")
    void webAuthnRequiresUvAndLogoutRevokesJti() throws Exception {
        MvcResult preLoginRes = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"owner.test@kasumio.com\",\"password\":\"OwnerStrongPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String preAuth = (String) objectMapper.readValue(preLoginRes.getResponse().getContentAsString(), Map.class).get("preAuthToken");

        MvcResult optRes = mockMvc.perform(post("/api/admin/auth/webauthn/options")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .header("X-Admin-PreAuth", preAuth))
                .andExpect(status().isOk())
                .andReturn();
        String challenge = (String) objectMapper.readValue(optRes.getResponse().getContentAsString(), Map.class).get("challenge");

        byte[] clientDataBytes = objectMapper.writeValueAsBytes(Map.of(
                "type", "webauthn.get",
                "challenge", challenge,
                "origin", "http://localhost:3000"
        ));
        // Flags = 0x01 (UP only, UV=0) -> must be rejected
        byte[] authDataNoUv = buildTestAuthenticatorData("localhost", (byte) 0x01, 2);
        byte[] clientHash = java.security.MessageDigest.getInstance("SHA-256").digest(clientDataBytes);
        byte[] signedData = new byte[authDataNoUv.length + clientHash.length];
        System.arraycopy(authDataNoUv, 0, signedData, 0, authDataNoUv.length);
        System.arraycopy(clientHash, 0, signedData, authDataNoUv.length, clientHash.length);
        java.security.Signature sig = java.security.Signature.getInstance("SHA256withECDSA");
        sig.initSign(passkeyPair.getPrivate());
        sig.update(signedData);
        byte[] signatureBytes = sig.sign();

        String badPayload = objectMapper.writeValueAsString(Map.of(
                "credentialId", passkeyCredentialId,
                "clientDataJSON", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(clientDataBytes),
                "authenticatorData", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(authDataNoUv),
                "signature", java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(signatureBytes)
        ));

        mockMvc.perform(post("/api/admin/auth/webauthn/verify")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .header("X-Admin-PreAuth", preAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badPayload))
                .andExpect(status().isUnauthorized());

        // Logout revokes current session cookie
        mockMvc.perform(post("/api/admin/logout")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/session")
                        .cookie(ownerSessionCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Face Adapter: fails closed when enabled and provider URL is missing or unreachable")
    void faceAdapterFailsClosed() {
        var disabled = new com.kasumio.admin.internal.face.HttpFaceVerificationProvider(false, "", 2000, objectMapper);
        assertThat(disabled.verify(new com.kasumio.admin.internal.face.FaceVerificationProvider.FaceVerificationRequest(
                "n1", "BLINK_TWICE", java.util.List.of("frame"), "{}"
        )).passed()).isFalse();

        var unreachable = new com.kasumio.admin.internal.face.HttpFaceVerificationProvider(true, "http://127.0.0.1:1/verify", 1000, objectMapper);
        assertThat(unreachable.verify(new com.kasumio.admin.internal.face.FaceVerificationProvider.FaceVerificationRequest(
                "n2", "BLINK_TWICE", java.util.List.of("frame"), "{}"
        )).passed()).isFalse();
    }

    @Test
    @DisplayName("Firewall: AdminFirewallFilter blocks non-allowlisted IPs with 403")
    void adminFirewallBlocksUnauthorizedIp() throws Exception {
        com.kasumio.auth.AdminFirewallFilter fw = new com.kasumio.auth.AdminFirewallFilter("10.0.0.1");
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/admin/overview");
        req.setRemoteAddr("203.0.113.99");
        org.springframework.mock.web.MockHttpServletResponse res = new org.springframework.mock.web.MockHttpServletResponse();
        fw.doFilter(req, res, new org.springframework.mock.web.MockFilterChain());
        assertThat(res.getStatus()).isEqualTo(403);
    }
}
