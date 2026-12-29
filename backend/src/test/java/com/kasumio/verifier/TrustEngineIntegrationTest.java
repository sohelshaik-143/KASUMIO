package com.kasumio.verifier;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.auth.JwtTokenProvider;
import com.kasumio.auth.dto.RegisterRequest;
import com.kasumio.evidence.*;
import com.kasumio.evidence.dto.EvidenceRequest;
import com.kasumio.skill.Skill;
import com.kasumio.skill.SkillRepository;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
public class TrustEngineIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private SkillRepository skillRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private VerifierProfileRepository verifierProfileRepository;
    @Autowired private EvidenceVersionRepository versionRepository;
    @Autowired private VerificationCaseRepository caseRepository;
    @Autowired private EvidenceAuditEventRepository auditEventRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtTokenProvider jwtTokenProvider;

    private String registerUser(String email, Role role, String name) throws Exception {
        RegisterRequest req = new RegisterRequest(email, "password123", role, name, null);
        String res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("token").asText();
    }

    private String createVerifierToken(String email, String name, String domains) {
        User v = new User(email, passwordEncoder.encode("VerifierPass123!"), Role.VERIFIER, null, UserStatus.ACTIVE);
        v.setFullName(name);
        v = userRepository.save(v);
        verifierProfileRepository.save(new VerifierProfile(v, domains, "Senior Engineer", null));
        return jwtTokenProvider.generateToken(v);
    }

    @Test
    @DisplayName("Security: Uploads lockdown, IDOR prevention, and VERIFIER self-registration block")
    void testSecurityControls() throws Exception {
        // 1. Confidential case attachments must not be publicly accessible
        mockMvc.perform(get("/uploads/case-attachments/secret.pdf"))
                .andExpect(status().isUnauthorized());

        // 2. Public registration as VERIFIER is prohibited
        RegisterRequest verifierReg = new RegisterRequest("rogue_v@example.com", "password123", Role.VERIFIER, "Rogue", null);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifierReg)))
                .andExpect(status().isBadRequest());

        // 3. IDOR: Unrelated active recruiter cannot read student evidence or trust report
        String studentToken = registerUser("s_idor@example.com", Role.STUDENT, "Student One");
        registerUser("r_idor@example.com", Role.RECRUITER, "Recruiter One");
        User activeRecruiter = userRepository.findByEmail("r_idor@example.com").orElseThrow();
        activeRecruiter.setStatus(UserStatus.ACTIVE);
        activeRecruiter = userRepository.save(activeRecruiter);
        String recruiterToken = jwtTokenProvider.generateToken(activeRecruiter);
        Skill skill = skillRepository.findByNameIgnoreCase("Java").orElseThrow();

        EvidenceRequest evReq = new EvidenceRequest(skill.getId(), "Auth Service", "JWT", "https://github.com/example/auth", EvidenceType.PROJECT);
        String evRes = mockMvc.perform(post("/api/evidence")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(evReq)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long evidenceId = objectMapper.readTree(evRes).get("id").asLong();

        mockMvc.perform(get("/api/evidence/" + evidenceId)
                        .header("Authorization", "Bearer " + recruiterToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/evidence/" + evidenceId + "/trust-report")
                        .header("Authorization", "Bearer " + recruiterToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/verifier/cases")
                        .header("Authorization", "Bearer " + recruiterToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("End-to-End Trust Engine: Versioning, Hash-Chained Audit, Verifier Decision & Dispute Second-Review")
    void testTrustEngineLifecycleAndDispute() throws Exception {
        String studentToken = registerUser("s_trust@example.com", Role.STUDENT, "Alice Candidate");
        Skill springSkill = skillRepository.findByNameIgnoreCase("Spring Boot").orElseThrow();
        String domain = springSkill.getCategory().toUpperCase();

        // 1. Create evidence -> v1 snapshot + audit event
        EvidenceRequest evReq = new EvidenceRequest(
                springSkill.getId(), "Order API", "Spring Boot REST service",
                "https://github.com/alice/order-api", EvidenceType.PROJECT);
        String evRes = mockMvc.perform(post("/api/evidence")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(evReq)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long evidenceId = objectMapper.readTree(evRes).get("id").asLong();

        List<EvidenceVersion> versionsAfterCreate = versionRepository.findByEvidenceIdOrderByVersionNumberDesc(evidenceId);
        assertEquals(1, versionsAfterCreate.size());
        assertTrue(versionsAfterCreate.get(0).isCurrent());
        assertEquals(64, versionsAfterCreate.get(0).getSha256Hash().length());

        // 2. Update evidence -> v2 snapshot, v1 superseded
        EvidenceRequest updateReq = new EvidenceRequest(
                springSkill.getId(), "Order API v2", "Added integration tests",
                "https://github.com/alice/order-api", EvidenceType.PROJECT);
        mockMvc.perform(put("/api/evidence/" + evidenceId)
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk());

        List<EvidenceVersion> versionsAfterUpdate = versionRepository.findByEvidenceIdOrderByVersionNumberDesc(evidenceId);
        assertEquals(2, versionsAfterUpdate.size());
        assertTrue(versionsAfterUpdate.get(0).isCurrent());
        assertFalse(versionsAfterUpdate.get(1).isCurrent());

        // 3. Request independent review
        String caseRes = mockMvc.perform(post("/api/evidence/" + evidenceId + "/request-review")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Ready for L3 check\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andReturn().getResponse().getContentAsString();
        long caseId = objectMapper.readTree(caseRes).get("id").asLong();

        // 4. Verifier 1 claims and records NOT_ESTABLISHED
        String verifier1Token = createVerifierToken("v1@kasumio.com", "Verifier One", domain);
        mockMvc.perform(post("/api/verifier/cases/" + caseId + "/claim")
                        .header("Authorization", "Bearer " + verifier1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        Map<String, Object> decisionPayload = Map.of(
                "decision", "NOT_ESTABLISHED",
                "scope", "Reviewed Spring Boot repository structure",
                "limitations", "No runtime execution performed",
                "rationale", "Missing test suite verification in commit",
                "coiAttested", true
        );
        mockMvc.perform(post("/api/verifier/cases/" + caseId + "/decisions")
                        .header("Authorization", "Bearer " + verifier1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(decisionPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECIDED"));

        // 5. Student opens dispute -> creates SECOND_REVIEW case
        mockMvc.perform(post("/api/evidence/" + evidenceId + "/disputes")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Tests are in src/test/java/OrderTests.java\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"));

        // 6. Original Verifier 1 is BLOCKED from claiming SECOND_REVIEW; Verifier 2 claims and verifies
        String verifier2Token = createVerifierToken("v2@kasumio.com", "Verifier Two", domain);
        String v2CasesRes = mockMvc.perform(get("/api/verifier/cases")
                        .header("Authorization", "Bearer " + verifier2Token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode v2Cases = objectMapper.readTree(v2CasesRes);
        long secondCaseId = v2Cases.get(0).get("id").asLong();

        mockMvc.perform(post("/api/verifier/cases/" + secondCaseId + "/claim")
                        .header("Authorization", "Bearer " + verifier1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/verifier/cases/" + secondCaseId + "/claim")
                        .header("Authorization", "Bearer " + verifier2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        Map<String, Object> secondDecision = Map.of(
                "decision", "VERIFIED",
                "scope", "Verified Spring Boot API and integration tests",
                "limitations", "Static inspection only",
                "rationale", "Confirmed tests in src/test/java",
                "coiAttested", true
        );
        mockMvc.perform(post("/api/verifier/cases/" + secondCaseId + "/decisions")
                        .header("Authorization", "Bearer " + verifier2Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(secondDecision)))
                .andExpect(status().isOk());

        // 7. Trust Report reflects VERIFIED + full audit trail
        mockMvc.perform(get("/api/evidence/" + evidenceId + "/trust-report")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrityDimension").value("HASH_RECORDED"))
                .andExpect(jsonPath("$.reviewDimension").value("VERIFIED"))
                .andExpect(jsonPath("$.latestDecision.decision").value("VERIFIED"))
                .andExpect(jsonPath("$.versions.length()").value(2));

        List<EvidenceAuditEvent> auditEvents = auditEventRepository.findByEvidenceIdOrderByCreatedAtAsc(evidenceId);
        assertTrue(auditEvents.size() >= 6);
        for (int i = 1; i < auditEvents.size(); i++) {
            assertNotNull(auditEvents.get(i).getEventHash());
            assertEquals(auditEvents.get(i - 1).getEventHash(), auditEvents.get(i).getPrevEventHash());
        }
    }

    @Test
    @DisplayName("Gate 3: Version-pinned decisions preserved on edit, soft-archive, discovery auth, and user PII scrub")
    void testGate3RefinementsAndSoftArchiveAndErasure() throws Exception {
        // 1. /api/discovery/candidates requires authentication
        mockMvc.perform(get("/api/discovery/candidates"))
                .andExpect(status().isUnauthorized());

        String studentToken = registerUser("s_gate3@example.com", Role.STUDENT, "Gate3 Student");
        Skill javaSkill = skillRepository.findByNameIgnoreCase("Java").orElseThrow();
        String domain = javaSkill.getCategory().toUpperCase();

        // 2. Create evidence v1 and verify it
        EvidenceRequest v1Req = new EvidenceRequest(javaSkill.getId(), "Gate3 API", "v1", "https://github.com/g3/api", EvidenceType.PROJECT);
        String evRes = mockMvc.perform(post("/api/evidence")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(v1Req)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long evidenceId = objectMapper.readTree(evRes).get("id").asLong();

        String caseRes = mockMvc.perform(post("/api/evidence/" + evidenceId + "/request-review")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long caseId = objectMapper.readTree(caseRes).get("id").asLong();

        String verifierToken = createVerifierToken("vg3@kasumio.com", "Gate3 Verifier", domain);
        mockMvc.perform(post("/api/verifier/cases/" + caseId + "/claim")
                        .header("Authorization", "Bearer " + verifierToken))
                .andExpect(status().isOk());

        Map<String, Object> verifyDecision = Map.of(
                "decision", "VERIFIED",
                "scope", "Reviewed v1 API",
                "limitations", "Static review",
                "rationale", "Clean implementation",
                "coiAttested", true
        );
        mockMvc.perform(post("/api/verifier/cases/" + caseId + "/decisions")
                        .header("Authorization", "Bearer " + verifierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifyDecision)))
                .andExpect(status().isOk());

        // 3. Edit evidence -> v2 created; historical v1 decision preserved, reviewDimension becomes STALE_NEW_VERSION
        EvidenceRequest v2Req = new EvidenceRequest(javaSkill.getId(), "Gate3 API v2", "Updated", "https://github.com/g3/api", EvidenceType.PROJECT);
        mockMvc.perform(put("/api/evidence/" + evidenceId)
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(v2Req)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/evidence/" + evidenceId + "/trust-report")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentVersionNumber").value(2))
                .andExpect(jsonPath("$.reviewDimension").value("STALE_NEW_VERSION"))
                .andExpect(jsonPath("$.latestDecision.decision").value("VERIFIED"))
                .andExpect(jsonPath("$.latestDecision.reviewedVersionNumber").value(1));

        // 4. Soft-archive: DELETE returns 204, hides from active list, preserves audit history
        mockMvc.perform(delete("/api/evidence/" + evidenceId)
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/evidence")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        assertFalse(auditEventRepository.findByEvidenceIdOrderByCreatedAtAsc(evidenceId).isEmpty());

        // 5. User PII scrub (DELETE /api/me) revokes token & anonymizes email
        mockMvc.perform(delete("/api/me")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Gate 4 Regression: Concurrent double-claim on same OPEN case yields exactly one 200 and one 409")
    void testConcurrentDoubleClaimReturns409ForLoser() throws Exception {
        String studentToken = registerUser("s_race@example.com", Role.STUDENT, "Race Student");
        Skill javaSkill = skillRepository.findByNameIgnoreCase("Java").orElseThrow();
        String domain = javaSkill.getCategory().toUpperCase();

        EvidenceRequest evReq = new EvidenceRequest(javaSkill.getId(), "Race API", "v1", "https://github.com/r/api", EvidenceType.PROJECT);
        String evRes = mockMvc.perform(post("/api/evidence")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(evReq)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long evidenceId = objectMapper.readTree(evRes).get("id").asLong();

        String caseRes = mockMvc.perform(post("/api/evidence/" + evidenceId + "/request-review")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long caseId = objectMapper.readTree(caseRes).get("id").asLong();

        String v1Token = createVerifierToken("vr1@kasumio.com", "Verifier R1", domain);
        String v2Token = createVerifierToken("vr2@kasumio.com", "Verifier R2", domain);

        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);

        java.util.concurrent.Callable<Integer> task1 = () -> {
            ready.countDown();
            start.await();
            return mockMvc.perform(post("/api/verifier/cases/" + caseId + "/claim")
                            .header("Authorization", "Bearer " + v1Token))
                    .andReturn().getResponse().getStatus();
        };
        java.util.concurrent.Callable<Integer> task2 = () -> {
            ready.countDown();
            start.await();
            return mockMvc.perform(post("/api/verifier/cases/" + caseId + "/claim")
                            .header("Authorization", "Bearer " + v2Token))
                    .andReturn().getResponse().getStatus();
        };

        var f1 = pool.submit(task1);
        var f2 = pool.submit(task2);
        ready.await();
        start.countDown();
        int s1 = f1.get();
        int s2 = f2.get();
        pool.shutdown();

        List<Integer> statuses = List.of(s1, s2);
        assertTrue(statuses.contains(200) && statuses.contains(409),
                "Expected one 200 and one 409, got: " + statuses);

        // Verify atomic version increment and transactionally consistent CASE_CLAIMED audit event
        VerificationCase claimedCase = caseRepository.findById(caseId).orElseThrow();
        assertEquals(CaseStatus.IN_REVIEW, claimedCase.getStatus());
        assertEquals(1L, claimedCase.getVersion());
        long claimAuditCount = auditEventRepository.findByEvidenceIdOrderByCreatedAtAsc(evidenceId).stream()
                .filter(e -> "CASE_CLAIMED".equals(e.getEventType()))
                .count();
        assertEquals(1L, claimAuditCount);
    }
}
