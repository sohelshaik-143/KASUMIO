package com.kasumio.verifier;

import com.kasumio.evidence.EvidenceVersion;
import com.kasumio.user.User;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Append-only scoped decision recorded by an independent VERIFIER.
 */
@Entity
@Table(name = "verification_decisions")
public class VerificationDecision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "case_id", nullable = false)
    private VerificationCase verificationCase;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "evidence_version_id")
    private EvidenceVersion evidenceVersion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "verifier_id", nullable = false)
    private User verifier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private VerifierDecisionType decision;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String scope;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String limitations;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String rationale;

    @Column(name = "verification_level", nullable = false, length = 32)
    private String verificationLevel = "L3_INDEPENDENTLY_REVIEWED";

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public VerificationDecision() {}

    public VerificationDecision(VerificationCase verificationCase, EvidenceVersion evidenceVersion, User verifier,
                                VerifierDecisionType decision, String scope, String limitations,
                                String rationale, Instant expiresAt) {
        this.verificationCase = verificationCase;
        this.evidenceVersion = evidenceVersion;
        this.verifier = verifier;
        this.decision = decision;
        this.scope = scope;
        this.limitations = limitations;
        this.rationale = rationale;
        this.expiresAt = expiresAt;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public VerificationCase getVerificationCase() { return verificationCase; }
    public EvidenceVersion getEvidenceVersion() { return evidenceVersion; }
    public User getVerifier() { return verifier; }
    public VerifierDecisionType getDecision() { return decision; }
    public String getScope() { return scope; }
    public String getLimitations() { return limitations; }
    public String getRationale() { return rationale; }
    public String getVerificationLevel() { return verificationLevel; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
