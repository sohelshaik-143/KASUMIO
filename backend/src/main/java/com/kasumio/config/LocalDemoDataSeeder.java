package com.kasumio.config;

import com.kasumio.organization.Organization;
import com.kasumio.organization.OrganizationApprovalStatus;
import com.kasumio.organization.OrganizationRepository;
import com.kasumio.organization.OrganizationType;
import com.kasumio.student.Student;
import com.kasumio.student.StudentRepository;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.user.UserStatus;
import com.kasumio.verifier.VerifierProfile;
import com.kasumio.verifier.VerifierProfileRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Clean data initializer: provides base login accounts with ZERO predefined mock data.
 * Seeds base verified accounts (Admin, Recruiter Demo, Student Demo) across local and prod profiles.
 */
@Component
@Profile({"local", "dev"})
public class LocalDemoDataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final StudentRepository studentRepository;
    private final OrganizationRepository organizationRepository;
    private final PasswordEncoder passwordEncoder;
    private final VerifierProfileRepository verifierProfileRepository;

    public LocalDemoDataSeeder(UserRepository userRepository,
                               StudentRepository studentRepository,
                               OrganizationRepository organizationRepository,
                               PasswordEncoder passwordEncoder,
                               VerifierProfileRepository verifierProfileRepository) {
        this.userRepository = userRepository;
        this.studentRepository = studentRepository;
        this.organizationRepository = organizationRepository;
        this.passwordEncoder = passwordEncoder;
        this.verifierProfileRepository = verifierProfileRepository;
    }

    @Override
    public void run(String... args) {
        // Shared approved organization for recruiter
        Organization demoOrg = organizationRepository.findByNameIgnoreCase("Kasumio Organization")
                .orElseGet(() -> {
                    Organization org = new Organization();
                    org.setName("Kasumio Organization");
                    org.setType(OrganizationType.COMPANY);
                    org.setWebsite("https://kasumio.com");
                    org.setApprovalStatus(OrganizationApprovalStatus.APPROVED);
                    return organizationRepository.save(org);
                });

        // Admin account is NEVER seeded with a known password. Use the one-time CLI/env bootstrap.

        // 2. Clean recruiter account - 0 opportunities, 0 candidates
        if (userRepository.findByEmail("recruiter@kasumio.com").isEmpty()) {
            User recruiter = new User();
            recruiter.setEmail("recruiter@kasumio.com");
            recruiter.setFullName("Recruiter");
            recruiter.setPasswordHash(passwordEncoder.encode("password123"));
            recruiter.setRole(Role.RECRUITER);
            recruiter.setStatus(UserStatus.ACTIVE);
            recruiter.setOrganization(demoOrg);
            userRepository.save(recruiter);
        } else {
            // Ensure existing recruiter account is ACTIVE and linked to approved organization
            User recruiter = userRepository.findByEmail("recruiter@kasumio.com").get();
            boolean changed = false;
            if (recruiter.getOrganization() == null || "Kasumio Demo Org".equalsIgnoreCase(recruiter.getOrganization().getName())) {
                recruiter.setOrganization(demoOrg);
                changed = true;
            }
            if ("Recruiter Demo".equalsIgnoreCase(recruiter.getFullName())) {
                recruiter.setFullName("Recruiter");
                changed = true;
            }
            if (recruiter.getStatus() != UserStatus.ACTIVE) {
                recruiter.setStatus(UserStatus.ACTIVE);
                changed = true;
            }
            if (changed) {
                userRepository.save(recruiter);
            }
        }

        // 3. Clean student account - 0 evidence, 0 dummy data
        User studentUser;
        if (userRepository.findByEmail("student@kasumio.com").isEmpty()) {
            studentUser = new User();
            studentUser.setEmail("student@kasumio.com");
            studentUser.setFullName("Student");
            studentUser.setPasswordHash(passwordEncoder.encode("password123"));
            studentUser.setRole(Role.STUDENT);
            studentUser.setStatus(UserStatus.ACTIVE);
            studentUser = userRepository.save(studentUser);
        } else {
            studentUser = userRepository.findByEmail("student@kasumio.com").get();
            if ("Student Demo".equalsIgnoreCase(studentUser.getFullName())) {
                studentUser.setFullName("Student");
                userRepository.save(studentUser);
            }
        }

        if (studentRepository.findByUser(studentUser).isEmpty()) {
            Student student = new Student();
            student.setUser(studentUser);
            student.setFullName("Student");
            student.setUniversity("State University");
            studentRepository.save(student);
        } else {
            Student student = studentRepository.findByUser(studentUser).get();
            if ("Student Demo".equalsIgnoreCase(student.getFullName())) {
                student.setFullName("Student");
                studentRepository.save(student);
            }
        }

        // 4. Clean independent verifier account for local Trust Engine testing
        User verifierUser = userRepository.findByEmail("verifier@kasumio.com").orElseGet(() -> {
            User v = new User();
            v.setEmail("verifier@kasumio.com");
            v.setFullName("Independent Verifier");
            v.setPasswordHash(passwordEncoder.encode("password123"));
            v.setRole(Role.VERIFIER);
            v.setStatus(UserStatus.ACTIVE);
            return userRepository.save(v);
        });
        if (verifierProfileRepository.findByUserId(verifierUser.getId()).isEmpty()) {
            verifierProfileRepository.save(new VerifierProfile(
                    verifierUser, "ALL", "Senior Technical Verifier (Local Demo)", null));
        }
    }
}
