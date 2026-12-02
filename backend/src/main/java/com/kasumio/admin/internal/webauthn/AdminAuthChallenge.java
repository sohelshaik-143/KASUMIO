package com.kasumio.admin.internal.webauthn;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_auth_challenges")
public class AdminAuthChallenge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 255)
    private String challenge;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 64)
    private String purpose;

    @Column(name = "challenge_prompt", length = 128)
    private String challengePrompt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private boolean used = false;

    public AdminAuthChallenge() {}

    public AdminAuthChallenge(String challenge, Long userId, String purpose, String challengePrompt, Instant expiresAt) {
        this.challenge = challenge;
        this.userId = userId;
        this.purpose = purpose;
        this.challengePrompt = challengePrompt;
        this.expiresAt = expiresAt;
        this.used = false;
    }

    public Long getId() { return id; }
    public String getChallenge() { return challenge; }
    public Long getUserId() { return userId; }
    public String getPurpose() { return purpose; }
    public String getChallengePrompt() { return challengePrompt; }
    public Instant getExpiresAt() { return expiresAt; }
    public boolean isUsed() { return used; }
    public void setUsed(boolean used) { this.used = used; }
}
