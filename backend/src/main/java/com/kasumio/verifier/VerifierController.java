package com.kasumio.verifier;

import com.kasumio.common.SecurityUtils;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.verifier.dto.VerifierCaseDto;
import com.kasumio.verifier.dto.VerifierDecisionRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/verifier")
@PreAuthorize("hasRole('VERIFIER')")
@Tag(name = "Verifier", description = "Independent human verification queue, case inspection, and scoped decisions")
public class VerifierController {

    private final VerifierCaseService caseService;
    private final VerifierProfileRepository profileRepository;
    private final UserRepository userRepository;

    public VerifierController(VerifierCaseService caseService,
                              VerifierProfileRepository profileRepository,
                              UserRepository userRepository) {
        this.caseService = caseService;
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
    }

    @GetMapping("/profile")
    @Operation(summary = "Get current verifier qualification and domain specialization profile")
    public ResponseEntity<Map<String, Object>> getMyProfile() {
        User user = SecurityUtils.getCurrentUser(userRepository);
        VerifierProfile profile = profileRepository.findByUserId(user.getId()).orElse(null);
        if (profile == null) {
            return ResponseEntity.ok(Map.of("configured", false, "email", user.getEmail()));
        }
        return ResponseEntity.ok(Map.of(
                "configured", true,
                "email", user.getEmail(),
                "fullName", user.getFullName() != null ? user.getFullName() : "",
                "domainSpecializations", profile.getDomainSpecializations(),
                "qualificationSummary", profile.getQualificationSummary() != null ? profile.getQualificationSummary() : "",
                "active", profile.isActive(),
                "maxConcurrentCases", profile.getMaxConcurrentCases()
        ));
    }

    @GetMapping("/cases")
    @Operation(summary = "List assigned cases and domain-matched open verification cases")
    public ResponseEntity<List<VerifierCaseDto>> listCases() {
        return ResponseEntity.ok(caseService.listCasesForCurrentVerifier());
    }

    @GetMapping("/cases/{caseId}")
    @Operation(summary = "Inspect a verification case")
    public ResponseEntity<VerifierCaseDto> getCase(@PathVariable Long caseId) {
        return ResponseEntity.ok(caseService.getCaseDetail(caseId));
    }

    @PostMapping("/cases/{caseId}/claim")
    @Operation(summary = "Claim an open verification case within authorized domain")
    public ResponseEntity<VerifierCaseDto> claimCase(@PathVariable Long caseId) {
        return ResponseEntity.ok(caseService.claimCase(caseId));
    }

    @PostMapping("/cases/{caseId}/decisions")
    @Operation(summary = "Submit a scoped, evidence-backed verification decision")
    public ResponseEntity<VerifierCaseDto> submitDecision(
            @PathVariable Long caseId,
            @Valid @RequestBody VerifierDecisionRequest request) {
        return ResponseEntity.ok(caseService.submitDecision(caseId, request));
    }
}
