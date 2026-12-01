package com.kasumio.auth;

/**
 * Port interface allowing AuthService to verify TOTP MFA for admin logins
 * without coupling the auth module to admin internals.
 */
public interface AdminMfaVerifier {
    boolean isMfaEnabled(Long userId);
    boolean verifyCodeOrRecovery(Long userId, String code);
}
