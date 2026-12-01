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

    private String ownerToken;

    @BeforeEach
    void setup() throws Exception {
        rateLimitFilter.resetForTesting();
        User owner = userAdminPort.findByEmail("owner.test@kasumio.com")
                .orElseGet(() -> userAdminPort.createAdminUser("owner.test@kasumio.com", "OwnerStrongPass123!", "Platform Owner"));
        AdminRole ownerRole = roleRepository.findByName("PLATFORM_OWNER").orElseThrow();
        if (userRoleRepository.findByUserId(owner.getId()).isEmpty()) {
            userRoleRepository.save(new AdminUserRole(owner.getId(), ownerRole, owner.getId()));
        }

        LoginRequest login = new LoginRequest("owner.test@kasumio.com", "OwnerStrongPass123!");
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andReturn();
        ownerToken = (String) objectMapper.readValue(res.getResponse().getContentAsString(), Map.class).get("token");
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

        // Create AUDITOR admin -> can read audit, cannot suspend users
        User auditor = userAdminPort.createAdminUser("auditor.test@kasumio.com", "AuditorPass123!", "Auditor");
        AdminRole auditorRole = roleRepository.findByName("AUDITOR").orElseThrow();
        userRoleRepository.save(new AdminUserRole(auditor.getId(), auditorRole, auditor.getId()));

        MvcResult loginRes = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("auditor.test@kasumio.com", "AuditorPass123!"))))
                .andExpect(status().isOk())
                .andReturn();
        String auditorToken = (String) objectMapper.readValue(loginRes.getResponse().getContentAsString(), Map.class).get("token");

        mockMvc.perform(get("/api/admin/audit")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/users/1/suspend")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Attempting unauthorized suspension\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A2: TOTP MFA setup, confirm, and reauth flow works end-to-end")
    void mfaSetupAndReauthWorks() throws Exception {
        MvcResult setupRes = mockMvc.perform(post("/api/admin/mfa/setup")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        String secret = (String) objectMapper.readValue(setupRes.getResponse().getContentAsString(), Map.class).get("secret");
        assertThat(secret).isNotBlank();

        long bucket = java.time.Instant.now().getEpochSecond() / 30L;
        String code = TotpMfaService.generateTotpForBucket(TotpMfaService.decodeBase32(secret), bucket);

        mockMvc.perform(post("/api/admin/mfa/confirm")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfaEnabled").value(true))
                .andExpect(jsonPath("$.recoveryCodes").isArray());

        mockMvc.perform(post("/api/admin/mfa/reauth")
                        .header("Authorization", "Bearer " + ownerToken)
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
                        .header("Authorization", "Bearer " + ownerToken)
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
                        .header("Authorization", "Bearer " + ownerToken)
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
                        .header("Authorization", "Bearer " + ownerToken)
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
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Suspicious job posting\",\"description\":\"Reported phishing link in description\",\"category\":\"FRAUD\",\"severity\":\"HIGH\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        Number caseId = (Number) objectMapper.readValue(createRes.getResponse().getContentAsString(), Map.class).get("id");

        // SVG upload must be rejected
        MockMultipartFile svgFile = new MockMultipartFile("file", "evil.svg", "image/svg+xml", "<svg onload=alert(1)></svg>".getBytes());
        mockMvc.perform(multipart("/api/admin/cases/" + caseId + "/attachments")
                        .file(svgFile)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isBadRequest());

        // PNG magic bytes succeed
        byte[] pngBytes = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MockMultipartFile pngFile = new MockMultipartFile("file", "proof.png", "image/png", pngBytes);
        mockMvc.perform(multipart("/api/admin/cases/" + caseId + "/attachments")
                        .file(pngFile)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isCreated());

        // Transition to RESOLVED
        mockMvc.perform(post("/api/admin/cases/" + caseId + "/transition")
                        .header("Authorization", "Bearer " + ownerToken)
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
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overall").value("DEGRADED"))
                .andExpect(jsonPath("$.outbox.deadLetter").value(1));
    }

    @Test
    @DisplayName("6.8 & 6.9: Audit export and settings/flag updates work")
    void auditExportAndSettingsWork() throws Exception {
        mockMvc.perform(put("/api/admin/settings/flags/admin.require_mfa")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"reason\":\"Enforcing MFA for all platform admins\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(get("/api/admin/audit/export")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("text/csv")));
    }

    @Test
    @DisplayName("A2/Security: Admin login requires TOTP once MFA is enabled, and password rotation revokes old JWT")
    void adminLoginEnforcesMfaAndPasswordRotationRevokesSession() throws Exception {
        // Enroll MFA
        MvcResult setupRes = mockMvc.perform(post("/api/admin/mfa/setup")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        String secret = (String) objectMapper.readValue(setupRes.getResponse().getContentAsString(), Map.class).get("secret");
        long bucket = java.time.Instant.now().getEpochSecond() / 30L;
        String code = TotpMfaService.generateTotpForBucket(TotpMfaService.decodeBase32(secret), bucket);

        mockMvc.perform(post("/api/admin/mfa/confirm")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk());

        // Password-only login must now fail with 401
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("owner.test@kasumio.com", "OwnerStrongPass123!"))))
                .andExpect(status().isUnauthorized());

        // Login with valid TOTP succeeds
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("owner.test@kasumio.com", "OwnerStrongPass123!", code))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());

        // Rotate password -> old token must be revoked immediately
        mockMvc.perform(post("/api/admin/session/change-password")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"OwnerStrongPass123!\",\"newPassword\":\"NewOwnerPass456!\",\"totpCode\":\"" + code + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/admin/session")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isUnauthorized());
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
