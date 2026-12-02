package com.kasumio.admin.internal.webauthn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.session.AdminSessionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;

@Service
public class WebAuthnVerificationService {

    private static final long CHALLENGE_TTL_SECONDS = 60L;
    private static final int FLAG_UP = 0x01;
    private static final int FLAG_UV = 0x04;

    private final AdminWebAuthnCredentialRepository credentialRepository;
    private final AdminAuthChallengeRepository challengeRepository;
    private final AdminSessionService sessionService;
    private final AdminAuditService auditService;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();
    private final String rpId;
    private final String rpName;
    private final Set<String> allowedOrigins;

    public WebAuthnVerificationService(
            AdminWebAuthnCredentialRepository credentialRepository,
            AdminAuthChallengeRepository challengeRepository,
            AdminSessionService sessionService,
            AdminAuditService auditService,
            ObjectMapper objectMapper,
            @Value("${kasumio.admin.webauthn.rp-id:localhost}") String rpId,
            @Value("${kasumio.admin.webauthn.rp-name:KASUMIO Admin}") String rpName,
            @Value("${kasumio.admin.webauthn.allowed-origins:http://localhost:3000,http://localhost:5173}") String allowedOriginsCsv) {
        this.credentialRepository = credentialRepository;
        this.challengeRepository = challengeRepository;
        this.sessionService = sessionService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.rpId = rpId.trim();
        this.rpName = rpName.trim();
        Set<String> origins = new HashSet<>();
        if (allowedOriginsCsv != null) {
            for (String o : allowedOriginsCsv.split(",")) {
                if (!o.trim().isEmpty()) {
                    origins.add(o.trim());
                }
            }
        }
        this.allowedOrigins = origins;
    }

    @Transactional(readOnly = true)
    public boolean hasPasskey(Long userId) {
        return credentialRepository.countByUserId(userId) > 0;
    }

    @Transactional(readOnly = true)
    public List<AdminWebAuthnCredential> listPasskeys(Long userId) {
        return credentialRepository.findByUserId(userId);
    }

    @Transactional
    public Map<String, Object> createRegistrationOptions(Long userId, String email) {
        String challenge = generateChallenge();
        challengeRepository.save(new AdminAuthChallenge(
                challenge, userId, "WEBAUTHN_REG", null, Instant.now().plusSeconds(CHALLENGE_TTL_SECONDS)
        ));

        List<Map<String, String>> excludeCredentials = credentialRepository.findByUserId(userId).stream()
                .map(c -> Map.of("type", "public-key", "id", c.getCredentialId()))
                .toList();

        return Map.of(
                "rp", Map.of("id", rpId, "name", rpName),
                "user", Map.of(
                        "id", Base64.getUrlEncoder().withoutPadding().encodeToString(String.valueOf(userId).getBytes(StandardCharsets.UTF_8)),
                        "name", email,
                        "displayName", "Platform Owner"
                ),
                "challenge", challenge,
                "pubKeyCredParams", List.of(
                        Map.of("type", "public-key", "alg", -7),
                        Map.of("type", "public-key", "alg", -257)
                ),
                "timeout", 60000,
                "authenticatorSelection", Map.of(
                        "residentKey", "preferred",
                        "userVerification", "required"
                ),
                "attestation", "none",
                "excludeCredentials", excludeCredentials
        );
    }

    @Transactional
    public AdminWebAuthnCredential completeRegistration(
            Long userId,
            String email,
            String credentialId,
            String clientDataJsonB64,
            String authenticatorDataB64,
            String publicKeySpkiB64,
            int coseAlg,
            String label) {
        byte[] clientDataBytes = decodeB64Url(clientDataJsonB64);
        byte[] authData = decodeB64Url(authenticatorDataB64);
        JsonNode clientData = parseAndValidateClientData(clientDataBytes, "webauthn.create", userId, "WEBAUTHN_REG");

        String algorithm = switch (coseAlg) {
            case -7 -> "ES256";
            case -257 -> "RS256";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported WebAuthn key algorithm");
        };

        long signCount = validateAuthenticatorData(authData, true);
        // Validate public key bytes can be parsed
        byte[] spkiBytes = decodeB64Url(publicKeySpkiB64);
        loadPublicKey(spkiBytes, algorithm);

        if (credentialRepository.findByCredentialIdAndUserId(credentialId, userId).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Passkey already registered");
        }

        String storedSpki = Base64.getEncoder().encodeToString(spkiBytes);
        AdminWebAuthnCredential cred = new AdminWebAuthnCredential(
                userId, credentialId, storedSpki, algorithm, signCount,
                label != null && !label.isBlank() ? label.trim() : "Owner Passkey"
        );
        cred = credentialRepository.save(cred);
        auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_PASSKEY_REGISTERED", "WEBAUTHN",
                String.valueOf(cred.getId()), "Registered hardware/platform passkey with UV=required",
                null, Map.of("algorithm", algorithm), "SUCCESS", null);
        return cred;
    }

    @Transactional
    public Map<String, Object> createAuthenticationOptions(Long userId) {
        List<AdminWebAuthnCredential> creds = credentialRepository.findByUserId(userId);
        if (creds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No passkey enrolled for administrator");
        }
        String challenge = generateChallenge();
        challengeRepository.save(new AdminAuthChallenge(
                challenge, userId, "WEBAUTHN_AUTH", null, Instant.now().plusSeconds(CHALLENGE_TTL_SECONDS)
        ));

        List<Map<String, String>> allowCredentials = creds.stream()
                .map(c -> Map.of("type", "public-key", "id", c.getCredentialId()))
                .toList();

        return Map.of(
                "challenge", challenge,
                "rpId", rpId,
                "timeout", 60000,
                "userVerification", "required",
                "allowCredentials", allowCredentials
        );
    }

    @Transactional
    public void verifyAssertion(
            Long userId,
            String email,
            String credentialId,
            String clientDataJsonB64,
            String authenticatorDataB64,
            String signatureB64) {
        AdminWebAuthnCredential cred = credentialRepository.findByCredentialIdAndUserId(credentialId, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed"));

        byte[] clientDataBytes = decodeB64Url(clientDataJsonB64);
        byte[] authData = decodeB64Url(authenticatorDataB64);
        byte[] signatureBytes = decodeB64Url(signatureB64);

        parseAndValidateClientData(clientDataBytes, "webauthn.get", userId, "WEBAUTHN_AUTH");
        long newSignCount = validateAuthenticatorData(authData, true);

        if ((cred.getSignCount() > 0 || newSignCount > 0) && newSignCount <= cred.getSignCount()) {
            auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_WEBAUTHN_SIGNCOUNT_ANOMALY", "WEBAUTHN",
                    String.valueOf(cred.getId()), "Passkey signCount did not advance", null, null, "FAILURE", null);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }

        byte[] clientDataHash = sha256(clientDataBytes);
        byte[] signedData = new byte[authData.length + clientDataHash.length];
        System.arraycopy(authData, 0, signedData, 0, authData.length);
        System.arraycopy(clientDataHash, 0, signedData, authData.length, clientDataHash.length);

        PublicKey publicKey = loadPublicKey(Base64.getDecoder().decode(cred.getPublicKeySpki()), cred.getAlgorithm());
        String jcaAlg = "ES256".equals(cred.getAlgorithm()) ? "SHA256withECDSA" : "SHA256withRSA";

        try {
            Signature sig = Signature.getInstance(jcaAlg);
            sig.initVerify(publicKey);
            sig.update(signedData);
            if (!sig.verify(signatureBytes)) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
            }
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (GeneralSecurityException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }

        cred.setSignCount(newSignCount);
        cred.setLastUsedAt(Instant.now());
        credentialRepository.save(cred);
    }

    @Transactional
    public void deletePasskey(Long userId, String email, Long credentialDbId) {
        AdminWebAuthnCredential cred = credentialRepository.findById(credentialDbId)
                .filter(c -> c.getUserId().equals(userId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Passkey not found"));
        if (credentialRepository.countByUserId(userId) <= 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot delete the last administrator passkey");
        }
        credentialRepository.delete(cred);
        sessionService.revokeAllForUser(userId, "Passkey removed");
        auditService.record(userId, email, "PLATFORM_OWNER", "ADMIN_PASSKEY_DELETED", "WEBAUTHN",
                String.valueOf(credentialDbId), "Deleted passkey and revoked active sessions", null, null, "SUCCESS", null);
    }

    private JsonNode parseAndValidateClientData(byte[] clientDataBytes, String expectedType, Long userId, String purpose) {
        try {
            JsonNode node = objectMapper.readTree(clientDataBytes);
            String type = node.path("type").asText("");
            String challenge = node.path("challenge").asText("");
            String origin = node.path("origin").asText("");

            if (!expectedType.equals(type)) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
            }
            if (!allowedOrigins.contains(origin)) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
            }

            AdminAuthChallenge stored = challengeRepository.findByChallengeAndUserIdAndPurpose(challenge, userId, purpose)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed"));
            if (stored.isUsed() || Instant.now().isAfter(stored.getExpiresAt())) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
            }
            stored.setUsed(true);
            challengeRepository.save(stored);
            return node;
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
    }

    private long validateAuthenticatorData(byte[] authData, boolean requireUserVerification) {
        if (authData == null || authData.length < 37) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
        byte[] expectedRpIdHash = sha256(rpId.getBytes(StandardCharsets.UTF_8));
        byte[] actualRpIdHash = Arrays.copyOfRange(authData, 0, 32);
        if (!MessageDigest.isEqual(expectedRpIdHash, actualRpIdHash)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
        int flags = authData[32] & 0xFF;
        if ((flags & FLAG_UP) == 0) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification failed");
        }
        if (requireUserVerification && (flags & FLAG_UV) == 0) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User verification is required");
        }
        return ByteBuffer.wrap(authData, 33, 4).getInt() & 0xFFFFFFFFL;
    }

    private PublicKey loadPublicKey(byte[] spkiBytes, String algorithm) {
        try {
            String keyAlg = "ES256".equals(algorithm) ? "EC" : "RSA";
            return KeyFactory.getInstance(keyAlg).generatePublic(new X509EncodedKeySpec(spkiBytes));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid WebAuthn public key");
        }
    }

    private String generateChallenge() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private byte[] decodeB64Url(String value) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing WebAuthn payload");
        }
        try {
            return Base64.getUrlDecoder().decode(value.trim());
        } catch (IllegalArgumentException e) {
            return Base64.getDecoder().decode(value.trim());
        }
    }

    private byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
