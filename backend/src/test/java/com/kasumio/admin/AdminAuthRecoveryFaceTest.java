package com.kasumio.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.auth.RateLimitFilter;
import com.kasumio.user.User;
import com.kasumio.user.UserAdminPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "kasumio.admin.face.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class AdminAuthRecoveryFaceTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserAdminPort userAdminPort;
    @Autowired private TotpMfaService totpMfaService;
    @Autowired private RateLimitFilter rateLimitFilter;

    @Test
    @DisplayName("Admin recovery flow advances cleanly to face challenge when face verification is enabled")
    void recoveryThenFaceChallengeSucceeds() throws Exception {
        rateLimitFilter.resetForTesting();
        User owner = userAdminPort.findByEmail("owner.test@kasumio.com")
                .orElseGet(() -> userAdminPort.createAdminUser("owner.test@kasumio.com", "OwnerStrongPass123!", "Platform Owner"));

        var setup = totpMfaService.initiateSetup(owner.getId(), owner.getEmail());
        String code = TotpMfaService.generateTotpForBucket(
                TotpMfaService.decodeBase32(setup.secret()),
                Instant.now().getEpochSecond() / 30L);
        List<String> recoveryCodes = totpMfaService.confirmSetup(owner.getId(), owner.getEmail(), "PLATFORM_OWNER", code);
        String recoveryCode = recoveryCodes.get(0);

        MvcResult csrfRes = mockMvc.perform(get("/api/admin/auth/csrf")).andExpect(status().isOk()).andReturn();
        var xsrfCookie = csrfRes.getResponse().getCookie("XSRF-TOKEN");

        MvcResult loginRes = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"owner.test@kasumio.com\",\"password\":\"OwnerStrongPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String preAuth1 = (String) objectMapper.readValue(loginRes.getResponse().getContentAsString(), Map.class).get("preAuthToken");

        MvcResult recRes = mockMvc.perform(post("/api/admin/auth/recovery")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .header("X-Admin-PreAuth", preAuth1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("recoveryCode", recoveryCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextStep").value("FACE"))
                .andReturn();
        String preAuth2 = (String) objectMapper.readValue(recRes.getResponse().getContentAsString(), Map.class).get("preAuthToken");

        mockMvc.perform(post("/api/admin/auth/face/challenge")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .header("X-Admin-PreAuth", preAuth2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nonce").isNotEmpty())
                .andExpect(jsonPath("$.challengePrompt").isNotEmpty());
    }
}
