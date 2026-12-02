package com.kasumio.auth;

import java.util.List;

/**
 * Port interface allowing JwtAuthenticationFilter and UserAdminPort to verify or revoke
 * server-side admin sessions without coupling auth/user modules to admin internals.
 */
public interface AdminSessionVerifier {

    boolean isSessionActive(String jti, Long userId, List<String> amr);

    void revokeAllForUser(Long userId, String reason);
}
