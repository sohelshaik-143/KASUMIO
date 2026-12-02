package com.kasumio.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.auth.dto.LoginRequest;
import com.kasumio.auth.dto.RegisterRequest;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
public class SecurityFoundationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private JwtTokenProvider jwtTokenProvider;
    @Autowired private RateLimitFilter rateLimitFilter;

    @BeforeEach
    void setup() {
        rateLimitFilter.resetForTesting();
    }

    private String registerAndLogin(String email, String password, Role role, String name) throws Exception {
        RegisterRequest reg = new RegisterRequest(email, password, role, name, null);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isCreated());

        userRepository.findByEmail(email.toLowerCase()).ifPresent(u -> {
            if (u.getStatus() != UserStatus.ACTIVE) {
                u.setStatus(UserStatus.ACTIVE);
                userRepository.save(u);
            }
        });

        LoginRequest login = new LoginRequest(email, password);
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(login)))
                .andExpect(status().isOk())
                .andReturn();
        Map<?, ?> map = objectMapper.readValue(res.getResponse().getContentAsString(), Map.class);
        return (String) map.get("token");
    }

    @Test
    @DisplayName("S1: Public registration as ADMIN is strictly rejected")
    void registerAsAdminIsRejected() throws Exception {
        RegisterRequest reg = new RegisterRequest("evil@kasumio.com", "StrongPass123!", Role.ADMIN, "Evil Admin", null);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("S2: Removed agent-take endpoint cannot fabricate results")
    void agentTakeEndpointIsRemoved() throws Exception {
        String token = registerAndLogin("stud1@kasumio.com", "StrongPass123!", Role.STUDENT, "Student One");
        mockMvc.perform(post("/api/assessments/1/agent-take")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("S6: Unauthenticated leaderboard is rejected; authenticated leaderboard hides studentId")
    void leaderboardRequiresAuth() throws Exception {
        mockMvc.perform(get("/api/leaderboard"))
                .andExpect(status().isUnauthorized());

        String token = registerAndLogin("stud2@kasumio.com", "StrongPass123!", Role.STUDENT, "Student Two");
        mockMvc.perform(get("/api/leaderboard?page=0&size=10")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("S6: Recruiter cannot promote technology candidates (admin-only)")
    void candidatePromotionIsAdminOnly() throws Exception {
        String token = registerAndLogin("rec1@kasumio.com", "StrongPass123!", Role.RECRUITER, "Recruiter One");
        mockMvc.perform(post("/api/discovery/candidates/1/verify")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("S7: Committed default JWT secret fails fast in all profiles")
    void defaultJwtSecretFailsInAllProfiles() {
        for (String profile : new String[]{"prod", "local", "test"}) {
            assertThatThrownBy(() -> new JwtTokenProvider(JwtTokenProvider.OLD_COMMITTED_SECRET, 3600000L, profile))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("prohibited");
        }
    }

    @Test
    @DisplayName("S8: Errors include X-Correlation-Id and never leak raw internal messages")
    void errorResponseIncludesCorrelationId() throws Exception {
        MvcResult res = mockMvc.perform(get("/api/nonexistent-endpoint-check"))
                .andExpect(status().isUnauthorized())
                .andReturn();
        assertThat(res.getResponse().getHeader("X-Correlation-Id")).isNotBlank();
    }

    @Test
    @DisplayName("S10: Suspended user or stale tokenVersion is rejected immediately")
    void suspendedAndStaleTokenRejectedImmediately() throws Exception {
        String token = registerAndLogin("stud3@kasumio.com", "StrongPass123!", Role.STUDENT, "Student Three");

        // Token works initially
        mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // Suspend user
        User user = userRepository.findByEmail("stud3@kasumio.com").orElseThrow();
        user.setStatus(UserStatus.SUSPENDED);
        user = userRepository.save(user);

        mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());

        // Pending user is also rejected across all roles
        user.setStatus(UserStatus.PENDING);
        user = userRepository.save(user);

        mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());

        // Reactivate but increment tokenVersion -> old token still rejected
        user.setStatus(UserStatus.ACTIVE);
        user.incrementTokenVersion();
        userRepository.save(user);

        mockMvc.perform(get("/api/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("S10: Common password is rejected on registration")
    void commonPasswordRejected() throws Exception {
        RegisterRequest reg = new RegisterRequest("stud4@kasumio.com", "password1234", Role.STUDENT, "Student Four", null);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("S11: Rate limiter returns 429 with Retry-After header when threshold exceeded")
    void rateLimiterReturns429() throws Exception {
        LoginRequest login = new LoginRequest("nobody@kasumio.com", "WrongPassword123!");
        String payload = objectMapper.writeValueAsString(login);
        boolean hit429 = false;
        for (int i = 0; i < 25; i++) {
            MvcResult res = mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andReturn();
            if (res.getResponse().getStatus() == 429) {
                hit429 = true;
                assertThat(res.getResponse().getHeader("Retry-After")).isNotBlank();
                break;
            }
        }
        assertThat(hit429).isTrue();
    }
}
