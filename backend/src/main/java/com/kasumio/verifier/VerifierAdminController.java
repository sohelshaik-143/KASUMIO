package com.kasumio.verifier;

import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import com.kasumio.verifier.dto.CreateVerifierRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/verifiers")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin Verifiers", description = "Admin provisioning and qualification management for independent VERIFIER accounts")
public class VerifierAdminController {

    private final UserRepository userRepository;
    private final VerifierProfileRepository profileRepository;
    private final PasswordEncoder passwordEncoder;

    public VerifierAdminController(UserRepository userRepository,
                                   VerifierProfileRepository profileRepository,
                                   PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping
    @Operation(summary = "List all configured independent verifiers")
    public ResponseEntity<List<Map<String, Object>>> listVerifiers() {
        List<Map<String, Object>> list = profileRepository.findAll().stream()
                .map(p -> Map.<String, Object>of(
                        "id", p.getId(),
                        "userId", p.getUser().getId(),
                        "email", p.getUser().getEmail(),
                        "fullName", p.getUser().getFullName() != null ? p.getUser().getFullName() : "",
                        "domainSpecializations", p.getDomainSpecializations(),
                        "active", p.isActive(),
                        "maxConcurrentCases", p.getMaxConcurrentCases()
                ))
                .toList();
        return ResponseEntity.ok(list);
    }

    @PostMapping
    @Transactional
    @Operation(summary = "Provision a new independent VERIFIER account with domain specializations")
    public ResponseEntity<Map<String, Object>> createVerifier(@Valid @RequestBody CreateVerifierRequest req) {
        String email = req.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Account with this email already exists");
        }
        User verifier = new User(email, passwordEncoder.encode(req.getPassword()), Role.VERIFIER, null, UserStatus.ACTIVE);
        verifier.setFullName(req.getFullName().trim());
        verifier = userRepository.save(verifier);

        VerifierProfile profile = new VerifierProfile(
                verifier, req.getDomainSpecializations().trim(),
                req.getQualificationSummary(), req.getCoiOrganizations());
        profile.setMaxConcurrentCases(req.getMaxConcurrentCases());
        profile = profileRepository.save(profile);

        return new ResponseEntity<>(Map.of(
                "id", profile.getId(),
                "userId", verifier.getId(),
                "email", verifier.getEmail(),
                "domainSpecializations", profile.getDomainSpecializations(),
                "active", profile.isActive()
        ), HttpStatus.CREATED);
    }
}
