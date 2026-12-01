package com.kasumio.admin.internal.mfa;

import com.kasumio.admin.audit.AdminAuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * RFC 6238 TOTP MFA service for administrative accounts, using standard JDK HmacSHA1 (no external dependency).
 */
@Service
public class TotpMfaService implements com.kasumio.auth.AdminMfaVerifier {

    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final long TIME_STEP_SECONDS = 30L;
    private static final int CODE_DIGITS = 6;
    private static final long REAUTH_TTL_SECONDS = 600L;

    private final AdminMfaCredentialRepository credentialRepository;
    private final AdminMfaRecoveryCodeRepository recoveryCodeRepository;
    private final AdminAuditService auditService;
    private final SecureRandom secureRandom = new SecureRandom();
    private final byte[] reauthSigningKey;

    public TotpMfaService(AdminMfaCredentialRepository credentialRepository,
                          AdminMfaRecoveryCodeRepository recoveryCodeRepository,
                          AdminAuditService auditService,
                          @Value("${kasumio.jwt.secret}") String signingSecret) {
        this.credentialRepository = credentialRepository;
        this.recoveryCodeRepository = recoveryCodeRepository;
        this.auditService = auditService;
        this.reauthSigningKey = sha256Bytes("reauth:" + signingSecret);
    }

    @Transactional(readOnly = true)
    public boolean isMfaEnabled(Long userId) {
        return credentialRepository.findByUserId(userId)
                .map(AdminMfaCredential::isEnabled)
                .orElse(false);
    }

    @Transactional
    public MfaSetupResult initiateSetup(Long userId, String email) {
        byte[] secretBytes = new byte[20];
        secureRandom.nextBytes(secretBytes);
        String base32Secret = encodeBase32(secretBytes);

        AdminMfaCredential cred = credentialRepository.findByUserId(userId)
                .orElseGet(() -> new AdminMfaCredential(userId, base32Secret));
        cred.setTotpSecret(base32Secret);
        cred.setEnabled(false);
        cred.setVerifiedAt(null);
        credentialRepository.save(cred);

        String otpauthUri = String.format("otpauth://totp/KASUMIO%%20Admin:%s?secret=%s&issuer=KASUMIO&digits=6&period=30",
                email, base32Secret);
        return new MfaSetupResult(base32Secret, otpauthUri);
    }

    @Transactional
    public List<String> confirmSetup(Long userId, String email, String roleName, String code) {
        AdminMfaCredential cred = credentialRepository.findByUserId(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "MFA setup has not been initiated"));
        if (!verifyTotpCode(cred.getTotpSecret(), code)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid TOTP verification code");
        }
        cred.setEnabled(true);
        cred.setVerifiedAt(Instant.now());
        credentialRepository.save(cred);

        recoveryCodeRepository.deleteByUserId(userId);
        List<String> plainCodes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String raw = generateRecoveryCode();
            plainCodes.add(raw);
            recoveryCodeRepository.save(new AdminMfaRecoveryCode(userId, sha256Hex(raw)));
        }

        auditService.record(userId, email, roleName, "ADMIN_MFA_ENABLED", "USER", String.valueOf(userId),
                "Administrator enabled TOTP MFA", null, Map.of("mfaEnabled", true), "SUCCESS", null);
        return plainCodes;
    }

    @Transactional
    public boolean verifyCodeOrRecovery(Long userId, String code) {
        if (code == null || code.isBlank()) return false;
        AdminMfaCredential cred = credentialRepository.findByUserId(userId).orElse(null);
        if (cred == null || !cred.isEnabled()) return false;

        String cleaned = code.trim();
        if (verifyTotpCode(cred.getTotpSecret(), cleaned)) {
            return true;
        }
        String hash = sha256Hex(cleaned.toUpperCase(Locale.ROOT));
        for (AdminMfaRecoveryCode rc : recoveryCodeRepository.findByUserIdAndUsedFalse(userId)) {
            if (MessageDigest.isEqual(rc.getCodeHash().getBytes(StandardCharsets.UTF_8), hash.getBytes(StandardCharsets.UTF_8))) {
                rc.setUsed(true);
                rc.setUsedAt(Instant.now());
                recoveryCodeRepository.save(rc);
                return true;
            }
        }
        return false;
    }

    public String issueReauthToken(Long userId) {
        long exp = Instant.now().getEpochSecond() + REAUTH_TTL_SECONDS;
        String payload = userId + ":" + exp;
        String sig = hmacHex(reauthSigningKey, payload);
        return payload + ":" + sig;
    }

    public boolean validateReauthToken(Long userId, String token) {
        if (token == null || token.isBlank()) return false;
        String[] parts = token.trim().split(":");
        if (parts.length != 3) return false;
        try {
            long tokenUserId = Long.parseLong(parts[0]);
            long exp = Long.parseLong(parts[1]);
            if (tokenUserId != userId || Instant.now().getEpochSecond() > exp) return false;
            String expectedSig = hmacHex(reauthSigningKey, parts[0] + ":" + parts[1]);
            return MessageDigest.isEqual(expectedSig.getBytes(StandardCharsets.UTF_8), parts[2].getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    public boolean verifyTotpCode(String base32Secret, String code) {
        if (code == null || !code.matches("\\d{6}")) return false;
        byte[] key = decodeBase32(base32Secret);
        long currentBucket = Instant.now().getEpochSecond() / TIME_STEP_SECONDS;
        for (long offset = -1; offset <= 1; offset++) {
            String expected = generateTotpForBucket(key, currentBucket + offset);
            if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8))) {
                return true;
            }
        }
        return false;
    }

    public static String generateTotpForBucket(byte[] key, long bucket) {
        try {
            byte[] data = ByteBuffer.allocate(8).putLong(bucket).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % (int) Math.pow(10, CODE_DIGITS);
            return String.format("%06d", otp);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute TOTP", e);
        }
    }

    private String generateRecoveryCode() {
        byte[] b = new byte[5];
        secureRandom.nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte value : b) {
            sb.append(String.format("%02X", value));
        }
        return sb.substring(0, 5) + "-" + sb.substring(5);
    }

    private static String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder();
        int buffer = 0, bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                out.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            out.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
        }
        return out.toString();
    }

    public static byte[] decodeBase32(String secret) {
        String clean = secret.trim().toUpperCase(Locale.ROOT).replace("=", "");
        ByteBuffer out = ByteBuffer.allocate((clean.length() * 5) / 8 + 1);
        int buffer = 0, bitsLeft = 0;
        for (char c : clean.toCharArray()) {
            int val = BASE32_ALPHABET.indexOf(c);
            if (val < 0) continue;
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out.put((byte) ((buffer >> (bitsLeft - 8)) & 0xFF));
                bitsLeft -= 8;
            }
        }
        byte[] result = new byte[out.position()];
        out.flip();
        out.get(result);
        return result;
    }

    private static byte[] sha256Bytes(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256Hex(String input) {
        byte[] digest = sha256Bytes(input);
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static String hmacHex(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : raw) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public record MfaSetupResult(String secret, String otpauthUri) {}
}
