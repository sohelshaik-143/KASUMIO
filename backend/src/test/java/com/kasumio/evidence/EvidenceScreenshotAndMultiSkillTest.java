package com.kasumio.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.auth.JwtTokenProvider;
import com.kasumio.auth.dto.RegisterRequest;
import com.kasumio.evidence.dto.EvidenceRequest;
import com.kasumio.skill.Skill;
import com.kasumio.skill.SkillRepository;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import com.kasumio.verifier.VerifierProfile;
import com.kasumio.verifier.VerifierProfileRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class EvidenceScreenshotAndMultiSkillTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private SkillRepository skillRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private VerifierProfileRepository verifierProfileRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtTokenProvider jwtTokenProvider;

    private String registerStudent(String email, String name) throws Exception {
        RegisterRequest req = new RegisterRequest(email, "password123", Role.STUDENT, name, null);
        String res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(res).get("token").asText();
    }

    private byte[] createSamplePng() throws Exception {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("Screenshot upload, authorized retrieval, IDOR block, and multi-skill evidence persistence")
    void screenshotAndMultiSkillLifecycle() throws Exception {
        String aliceToken = registerStudent("alice.ev@example.com", "Alice");
        String bobToken = registerStudent("bob.ev@example.com", "Bob");

        byte[] pngBytes = createSamplePng();
        MockMultipartFile file = new MockMultipartFile("file", "proof.png", "image/png", pngBytes);

        String uploadRes = mockMvc.perform(multipart("/api/evidence/screenshot")
                        .file(file)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.screenshotKey", not(emptyString())))
                .andReturn().getResponse().getContentAsString();
        String screenshotKey = objectMapper.readTree(uploadRes).get("screenshotKey").asText();

        Skill javaSkill = skillRepository.findByNameIgnoreCase("Java").orElseThrow();
        Skill springSkill = skillRepository.findByNameIgnoreCase("Spring Boot").orElseThrow();
        Skill mysqlSkill = skillRepository.findByNameIgnoreCase("MySQL").orElseThrow();

        EvidenceRequest req = new EvidenceRequest(
                javaSkill.getId(),
                "Fullstack Order Engine",
                "Multi-skill project with screenshot proof",
                "https://github.com/alice/order-engine",
                EvidenceType.PROJECT
        );
        req.setSkillIds(List.of(javaSkill.getId(), springSkill.getId(), mysqlSkill.getId()));
        req.setScreenshotKey(screenshotKey);

        mockMvc.perform(post("/api/evidence")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.screenshotUrl").value("/api/evidence/screenshots/" + screenshotKey))
                .andExpect(jsonPath("$.skills", hasSize(3)));

        // Owner can retrieve screenshot bytes
        mockMvc.perform(get("/api/evidence/screenshots/" + screenshotKey)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));

        // Unrelated student is blocked (IDOR)
        mockMvc.perform(get("/api/evidence/screenshots/" + screenshotKey)
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Stale evidence version cannot be decided by verifier and Trust Engine decision marks evidence verified")
    void staleVersionBlockedAndVerifiedReflected() throws Exception {
        String aliceToken = registerStudent("alice.te@example.com", "Alice TE");
        Skill javaSkill = skillRepository.findByNameIgnoreCase("Java").orElseThrow();

        EvidenceRequest req = new EvidenceRequest(
                javaSkill.getId(), "Ledger Core", "Initial v1",
                "https://github.com/alice/ledger", EvidenceType.PROJECT);
        String evRes = mockMvc.perform(post("/api/evidence")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long evidenceId = objectMapper.readTree(evRes).get("id").asLong();

        // Request verification -> opens case on v1
        String caseRes = mockMvc.perform(post("/api/evidence/" + evidenceId + "/request-review")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Initial review\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long caseId = objectMapper.readTree(caseRes).get("id").asLong();

        User v = new User("verifier.stale@example.com", passwordEncoder.encode("VerifierPass123!"), Role.VERIFIER, null, UserStatus.ACTIVE);
        v.setFullName("Verifier One");
        v = userRepository.save(v);
        verifierProfileRepository.save(new VerifierProfile(v, javaSkill.getCategory().toUpperCase(), "Staff Engineer", null));
        String verifierToken = jwtTokenProvider.generateToken(v);

        // Claim case v1
        mockMvc.perform(post("/api/verifier/cases/" + caseId + "/claim")
                        .header("Authorization", "Bearer " + verifierToken))
                .andExpect(status().isOk());

        // Student edits evidence -> creates v2 (v1 is no longer current)
        EvidenceRequest updateReq = new EvidenceRequest(
                javaSkill.getId(), "Ledger Core v2", "Edited after claim",
                "https://github.com/alice/ledger-v2", EvidenceType.PROJECT);
        mockMvc.perform(put("/api/evidence/" + evidenceId)
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateReq)))
                .andExpect(status().isOk());

        // Verifier attempting to decide stale v1 case must be rejected with 409 Conflict
        Map<String, Object> decisionBody = Map.of(
                "decision", "VERIFIED",
                "scope", "Core Java",
                "limitations", "Static review only",
                "rationale", "Reviewed Core Java implementation and build proof",
                "coiAttested", true
        );
        mockMvc.perform(post("/api/verifier/cases/" + caseId + "/decisions")
                        .header("Authorization", "Bearer " + verifierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(decisionBody)))
                .andExpect(status().isConflict());

        // Open new case on v2, claim, and decide -> evidence becomes verified in /api/evidence
        String case2Res = mockMvc.perform(post("/api/evidence/" + evidenceId + "/request-review")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Review v2\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long case2Id = objectMapper.readTree(case2Res).get("id").asLong();

        mockMvc.perform(post("/api/verifier/cases/" + case2Id + "/claim")
                        .header("Authorization", "Bearer " + verifierToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/verifier/cases/" + case2Id + "/decisions")
                        .header("Authorization", "Bearer " + verifierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(decisionBody)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/evidence/" + evidenceId)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));
    }
}
