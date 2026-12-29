package com.kasumio.auth;

import com.kasumio.auth.dto.AuthResponse;
import com.kasumio.auth.dto.LoginRequest;
import com.kasumio.auth.dto.RegisterRequest;
import com.kasumio.auth.dto.UserDto;
import com.kasumio.common.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Tag(name = "Authentication", description = "Endpoints for user registration, authentication, and session identity")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/auth/register")
    @Operation(summary = "Register a new user account")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @PostMapping("/auth/login")
    @Operation(summary = "Authenticate user and receive JWT token")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/me")
    @Operation(summary = "Get current authenticated user profile")
    public ResponseEntity<UserDto> getCurrentUser() {
        String email = SecurityUtils.getCurrentUserEmail();
        UserDto userDto = authService.getCurrentUserDto(email);
        return ResponseEntity.ok(userDto);
    }

    @DeleteMapping("/me")
    @Operation(summary = "Deactivate current user account and scrub primary PII")
    public ResponseEntity<Void> deleteCurrentUser() {
        String email = SecurityUtils.getCurrentUserEmail();
        authService.scrubAndDeactivateCurrentUser(email);
        return ResponseEntity.noContent().build();
    }
}
