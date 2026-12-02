package com.kasumio.auth;

import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * Central policy component for owner-only admin authentication and required assurance factors.
 */
@Component
public class AdminAuthPolicy {

    private final String ownerEmail;
    private final boolean adminAuthEnabled;
    private final boolean faceVerificationEnabled;
    private final boolean cookieSecure;
    private final long sessionMaxAgeMs;

    public AdminAuthPolicy(
            @Value("${kasumio.admin.owner-email:}") String ownerEmail,
            @Value("${kasumio.admin.auth-enabled:false}") boolean adminAuthEnabled,
            @Value("${kasumio.admin.face.enabled:false}") boolean faceVerificationEnabled,
            @Value("${kasumio.admin.cookie-secure:true}") boolean cookieSecure,
            @Value("${kasumio.admin.session-max-age-ms:14400000}") long sessionMaxAgeMs) {
        this.ownerEmail = ownerEmail != null ? ownerEmail.trim() : "";
        this.adminAuthEnabled = adminAuthEnabled;
        this.faceVerificationEnabled = faceVerificationEnabled;
        this.cookieSecure = cookieSecure;
        this.sessionMaxAgeMs = sessionMaxAgeMs;
    }

    public boolean isAdminAuthEnabled() {
        return adminAuthEnabled;
    }

    public boolean isFaceVerificationEnabled() {
        return faceVerificationEnabled;
    }

    public boolean isCookieSecure() {
        return cookieSecure;
    }

    public long getSessionMaxAgeMs() {
        return sessionMaxAgeMs;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public boolean isOwnerAdmin(User user) {
        if (!adminAuthEnabled || ownerEmail.isEmpty() || user == null) {
            return false;
        }
        return user.getRole() == Role.ADMIN
                && user.getStatus() == UserStatus.ACTIVE
                && ownerEmail.equalsIgnoreCase(user.getEmail());
    }

    public boolean hasRequiredAmr(Collection<String> amr) {
        if (amr == null || !amr.contains("PASSWORD")) {
            return false;
        }
        boolean hasSecondFactor = amr.contains("WEBAUTHN") || amr.contains("RECOVERY");
        if (!hasSecondFactor) {
            return false;
        }
        if (faceVerificationEnabled && !amr.contains("FACE")) {
            return false;
        }
        return true;
    }
}
