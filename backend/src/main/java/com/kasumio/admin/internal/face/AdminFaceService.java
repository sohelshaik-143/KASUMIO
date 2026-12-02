package com.kasumio.admin.internal.face;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.session.AdminSessionService;
import com.kasumio.admin.internal.webauthn.AdminAuthChallenge;
import com.kasumio.admin.internal.webauthn.AdminAuthChallengeRepository;
import com.kasumio.auth.AdminAuthPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class AdminFaceService {

    private static final long NONCE_TTL_SECONDS = 60L;
    private static final List<String> CHALLENGES = List.of(
            "TURN_HEAD_LEFT", "TURN_HEAD_RIGHT", "BLINK_TWICE", "NOD_HEAD"
    );

    private final AdminFaceEnrollmentRepository enrollmentRepository;
    private final AdminAuthChallengeRepository challengeRepository;
    private final FaceVerificationProvider provider;
    private final AdminSessionService sessionService;
    private final AdminAuditService auditService;
    private final AdminAuthPolicy authPolicy;
    private final String encryptionKeyRaw;
    private final int retentionDays;
    private final SecureRandom secureRandom = new SecureRandom();

    public AdminFaceService(
            AdminFaceEnrollmentRepository enrollmentRepository,
            AdminAuthChallengeRepository challengeRepository,
            FaceVerificationProvider provider,
            AdminSessionService sessionService,
            AdminAuditService auditService,
            AdminAuthPolicy authPolicy,
            @Value("${kasumio.admin.face.encryption-key:}") String encryptionKeyRaw,
            @Value("${kasumio.admin.face.retention-days:365}") int retentionDays) {
        this.enrollmentRepository = enrollmentRepository;
        this.challengeRepository = challengeRepository;
        this.provider = provider;
        this.sessionService = sessionService;
        this.auditService = auditService;
        this.authPolicy = authPolicy;
        this.encryptionKeyRaw = encryptionKeyRaw != null ? encryptionKeyRaw.trim() : "";
        this.retentionDays = Math.max(1, retentionDays);
    }

    @Transactional(readOnly = true)
    public boolean isEnrolled(Long userId) {
        return enrollmentRepository.findByUserId(userId)
                .map(e -> e.isConsentGranted() && Instant.now().isBefore(e.getRetentionExpiresAt()))
                .orElse(false);
    }

    @Transactional
    public Map<String, Object> issueChallenge(Long userId) {
        if (!authPolicy.isFaceVerificationEnabled()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Face verification is not enabled");
        }
        byte[] nonceBytes = new byte[24];
        secureRandom.nextBytes(nonceBytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes);
        String prompt = CHALLENGES.get(secureRandom.nextInt(CHALLENGES.size()));

        challengeRepository.save(new AdminAuthChallenge(
                nonce, userId, "FACE_VERIFY", prompt, Instant.now().plusSeconds(NONCE_TTL_SECONDS)
        ));
        return Map.of("nonce", nonce, "challengePrompt", prompt, "expiresInSeconds", NONCE_TTL_SECONDS);
    }

    @Transactional
    public void verifyLiveChallenge(Long userId, String email, String nonce, List<String> framesBase64) {
        if (!authPolicy.isFaceVerificationEnabled()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
        AdminAuthChallenge challenge = challengeRepository.findByChallengeAndUserIdAndPurpose(nonce, userId, "FACE_VERIFY")
                .orElse(null);
        if (challenge == null || challenge.isUsed() || Instant.now().isAfter(challenge.getExpiresAt())) {
            auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_VERIFY", "FACE",
                    String.valueOf(userId), "Invalid or expired face challenge nonce", null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
        challenge.setUsed(true);
        challengeRepository.save(challenge);

        AdminFaceEnrollment enrollment = enrollmentRepository.findByUserId(userId).orElse(null);
        if (enrollment == null || !enrollment.isConsentGranted() || Instant.now().isAfter(enrollment.getRetentionExpiresAt())) {
            auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_VERIFY", "FACE",
                    String.valueOf(userId), "No active consented face enrollment", null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }

        if (framesBase64 == null || framesBase64.isEmpty()) {
            auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_VERIFY", "FACE",
                    String.valueOf(userId), "No live camera frames supplied", null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }

        String decryptedEmbedding;
        try {
            decryptedEmbedding = decrypt(enrollment.getEncryptedEmbedding());
        } catch (Exception e) {
            auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_VERIFY", "FACE",
                    String.valueOf(userId), "Embedding decryption failed", null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }

        FaceVerificationProvider.FaceVerificationResult result = provider.verify(
                new FaceVerificationProvider.FaceVerificationRequest(
                        nonce, challenge.getChallengePrompt(), framesBase64, decryptedEmbedding
                )
        );
        if (!result.passed()) {
            auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_VERIFY", "FACE",
                    String.valueOf(userId), "Face verification denied: " + result.auditReason(), null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }

        auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_VERIFY", "FACE",
                String.valueOf(userId), "Face verification succeeded via external provider", null, null, "SUCCESS", null);
    }

    @Transactional
    public void enrollEmbedding(Long userId, String email, String embeddingJson, boolean consentGranted, String consentVersion) {
        if (!consentGranted) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Explicit biometric consent is required");
        }
        if (embeddingJson == null || embeddingJson.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Live biometric embedding is required");
        }
        String encrypted = encrypt(embeddingJson);
        Instant now = Instant.now();
        Instant retentionExpiresAt = now.plus(retentionDays, ChronoUnit.DAYS);

        AdminFaceEnrollment enrollment = enrollmentRepository.findByUserId(userId)
                .map(existing -> {
                    existing.setEncryptedEmbedding(encrypted);
                    existing.setRetentionExpiresAt(retentionExpiresAt);
                    existing.setUpdatedAt(now);
                    return existing;
                })
                .orElseGet(() -> new AdminFaceEnrollment(
                        userId, encrypted, true,
                        consentVersion != null ? consentVersion : "v1",
                        now, retentionExpiresAt
                ));
        enrollmentRepository.save(enrollment);
        sessionService.revokeAllForUser(userId, "Biometric enrollment updated");
        auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_ENROLLED", "FACE",
                String.valueOf(userId), "Enrolled encrypted biometric embedding with explicit consent", null, null, "SUCCESS", null);
    }

    @Transactional
    public void deleteEnrollment(Long userId, String email) {
        enrollmentRepository.deleteByUserId(userId);
        sessionService.revokeAllForUser(userId, "Biometric enrollment deleted");
        auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_FACE_DELETED", "FACE",
                String.valueOf(userId), "Deleted biometric enrollment and revoked sessions", null, null, "SUCCESS", null);
    }

    private String encrypt(String plaintext) {
        try {
            SecretKey key = deriveKey();
            byte[] iv = new byte[12];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Biometric encryption failed");
        }
    }

    private String decrypt(String encoded) throws Exception {
        SecretKey key = deriveKey();
        byte[] combined = Base64.getDecoder().decode(encoded);
        byte[] iv = Arrays.copyOfRange(combined, 0, 12);
        byte[] ciphertext = Arrays.copyOfRange(combined, 12, combined.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    private SecretKey deriveKey() {
        if (encryptionKeyRaw.length() < 32) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "FACE_EMBEDDING_ENCRYPTION_KEY is not configured");
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(encryptionKeyRaw.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(hash, "AES");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
