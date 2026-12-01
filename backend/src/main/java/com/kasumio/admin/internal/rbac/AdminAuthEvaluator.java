package com.kasumio.admin.internal.rbac;

import com.kasumio.admin.internal.mfa.TotpMfaService;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserAdminPort;
import com.kasumio.user.UserStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Spring Security SpEL evaluator for fine-grained admin permissions and re-authentication checks.
 */
@Component("adminAuth")
public class AdminAuthEvaluator {

    private final UserAdminPort userAdminPort;
    private final AdminUserRoleRepository userRoleRepository;
    private final TotpMfaService mfaService;

    public AdminAuthEvaluator(UserAdminPort userAdminPort,
                              AdminUserRoleRepository userRoleRepository,
                              TotpMfaService mfaService) {
        this.userAdminPort = userAdminPort;
        this.userRoleRepository = userRoleRepository;
        this.mfaService = mfaService;
    }

    public boolean hasPermission(String permission) {
        User user = getCurrentAdminUserOrNull();
        if (user == null) return false;
        return userRoleRepository.findByUserId(user.getId())
                .map(aur -> aur.getRole().getPermissions().stream()
                        .anyMatch(p -> p.getName().equals(permission)))
                .orElse(false);
    }

    public boolean isPlatformOwner() {
        User user = getCurrentAdminUserOrNull();
        if (user == null) return false;
        return userRoleRepository.findByUserId(user.getId())
                .map(aur -> "PLATFORM_OWNER".equals(aur.getRole().getName()))
                .orElse(false);
    }

    public AdminActor requireCurrentActor() {
        User user = getCurrentAdminUserOrNull();
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required");
        }
        AdminUserRole aur = userRoleRepository.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "No admin role assigned"));
        Set<String> perms = aur.getRole().getPermissions().stream()
                .map(AdminPermission::getName)
                .collect(Collectors.toSet());
        return new AdminActor(user.getId(), user.getEmail(), aur.getRole().getName(), perms);
    }

    public void requireReauthIfMfaEnabled(Long userId, String reauthToken) {
        if (mfaService.isMfaEnabled(userId) && !mfaService.validateReauthToken(userId, reauthToken)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Recent MFA re-authentication required for this sensitive action");
        }
    }

    private User getCurrentAdminUserOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return null;
        String email = auth.getName();
        return userAdminPort.findByEmail(email)
                .filter(u -> u.getRole() == Role.ADMIN && u.getStatus() == UserStatus.ACTIVE)
                .orElse(null);
    }

    public record AdminActor(Long userId, String email, String roleName, Set<String> permissions) {}
}
