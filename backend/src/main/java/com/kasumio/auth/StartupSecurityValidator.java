package com.kasumio.auth;

import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

/**
 * Enforces fail-closed startup security invariants:
 * - Blocks local/dev profiles and H2 datasources in prod
 * - Enforces at most one ADMIN account matching ADMIN_OWNER_EMAIL
 * - Supports one-time env/CLI Argon2id bootstrap for the owner admin account without logging secrets
 */
@Component
public class StartupSecurityValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupSecurityValidator.class);

    private final Environment environment;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String ownerEmail;
    private final String bootstrapEmail;
    private final String bootstrapPassword;

    public StartupSecurityValidator(
            Environment environment,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${kasumio.admin.owner-email:}") String ownerEmail,
            @Value("${ADMIN_BOOTSTRAP_EMAIL:}") String bootstrapEmail,
            @Value("${ADMIN_BOOTSTRAP_PASSWORD:}") String bootstrapPassword) {
        this.environment = environment;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.ownerEmail = ownerEmail != null ? ownerEmail.trim() : "";
        this.bootstrapEmail = bootstrapEmail != null ? bootstrapEmail.trim() : "";
        this.bootstrapPassword = bootstrapPassword != null ? bootstrapPassword : "";
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        validateProdEnvironment();
        bootstrapOwnerAdminIfRequested();
        validateSingleOwnerAdmin();
    }

    private void validateProdEnvironment() {
        List<String> activeProfiles = Arrays.asList(environment.getActiveProfiles());
        boolean isProd = activeProfiles.stream().anyMatch(p -> "prod".equalsIgnoreCase(p));
        if (!isProd) {
            return;
        }
        boolean hasLocalOrDev = activeProfiles.stream()
                .anyMatch(p -> "local".equalsIgnoreCase(p) || "dev".equalsIgnoreCase(p));
        if (hasLocalOrDev) {
            throw new IllegalStateException("Production startup aborted: 'local' or 'dev' profile cannot be active alongside 'prod'.");
        }
        String datasourceUrl = environment.getProperty("spring.datasource.url", "");
        if (datasourceUrl.toLowerCase().contains("jdbc:h2:")) {
            throw new IllegalStateException("Production startup aborted: H2 datasource is strictly prohibited in 'prod'.");
        }
    }

    private void bootstrapOwnerAdminIfRequested() {
        if (bootstrapEmail.isEmpty() || bootstrapPassword.isEmpty()) {
            return;
        }
        if (ownerEmail.isEmpty() || !ownerEmail.equalsIgnoreCase(bootstrapEmail)) {
            throw new IllegalStateException("Admin bootstrap aborted: ADMIN_BOOTSTRAP_EMAIL must match ADMIN_OWNER_EMAIL.");
        }
        if (bootstrapPassword.length() < 12) {
            throw new IllegalStateException("Admin bootstrap aborted: ADMIN_BOOTSTRAP_PASSWORD must be at least 12 characters.");
        }
        List<User> existingAdmins = userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.ADMIN)
                .toList();
        if (!existingAdmins.isEmpty()) {
            return;
        }
        if (userRepository.existsByEmail(ownerEmail.toLowerCase())) {
            throw new IllegalStateException("Admin bootstrap aborted: non-admin account already exists for owner email.");
        }
        User admin = new User(ownerEmail.toLowerCase(), passwordEncoder.encode(bootstrapPassword), Role.ADMIN, null, UserStatus.ACTIVE);
        admin.setFullName("Platform Owner");
        userRepository.save(admin);
        log.info("Bootstrapped owner administrator account via environment configuration.");
    }

    private void validateSingleOwnerAdmin() {
        List<User> admins = userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.ADMIN)
                .toList();
        if (admins.size() > 1) {
            throw new IllegalStateException("Security invariant violated: at most one ADMIN account may exist, found " + admins.size());
        }
        if (admins.size() == 1) {
            if (ownerEmail.isEmpty()) {
                throw new IllegalStateException("Security invariant violated: an ADMIN account exists but ADMIN_OWNER_EMAIL is not configured.");
            }
            String actualEmail = admins.get(0).getEmail();
            if (!ownerEmail.equalsIgnoreCase(actualEmail)) {
                throw new IllegalStateException("Security invariant violated: ADMIN account email does not match ADMIN_OWNER_EMAIL.");
            }
        }
    }
}
