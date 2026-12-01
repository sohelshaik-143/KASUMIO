package com.kasumio.user;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Public module boundary for administrative user operations.
 * Prevents the admin module from coupling directly to UserRepository.
 */
@Service
public class UserAdminPort {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserAdminPort(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public Optional<User> findById(Long id) {
        return userRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public Optional<User> findByEmail(String email) {
        return userRepository.findByEmail(email);
    }

    @Transactional(readOnly = true)
    public Page<User> searchUsers(String query, Role role, UserStatus status, Pageable pageable) {
        Specification<User> spec = (root, cq, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("email")), pattern),
                        cb.like(cb.lower(root.get("fullName")), pattern)
                ));
            }
            if (role != null) {
                predicates.add(cb.equal(root.get("role"), role));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return userRepository.findAll(spec, pageable);
    }

    @Transactional
    public User save(User user) {
        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public long countByRole(Role role) {
        return userRepository.count((root, cq, cb) -> cb.equal(root.get("role"), role));
    }

    @Transactional(readOnly = true)
    public long countByRoleAndStatus(Role role, UserStatus status) {
        return userRepository.count((root, cq, cb) -> cb.and(
                cb.equal(root.get("role"), role),
                cb.equal(root.get("status"), status)
        ));
    }

    @Transactional(readOnly = true)
    public long countAll() {
        return userRepository.count();
    }

    @Transactional
    public User createAdminUser(String email, String rawPassword, String fullName) {
        String normalized = email.trim().toLowerCase();
        if (userRepository.existsByEmail(normalized)) {
            throw new IllegalArgumentException("User already exists with email: " + normalized);
        }
        User admin = new User(normalized, passwordEncoder.encode(rawPassword), Role.ADMIN, null, UserStatus.ACTIVE);
        admin.setFullName(fullName);
        return userRepository.save(admin);
    }

    @Transactional
    public void changeAdminPassword(Long userId, String currentPassword, String newPassword) {
        User admin = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Administrator not found"));
        if (!passwordEncoder.matches(currentPassword, admin.getPasswordHash())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "Current password is incorrect");
        }
        if (newPassword == null || newPassword.length() < 12 || newPassword.length() > 128) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Admin password must be between 12 and 128 characters");
        }
        boolean hasUpper = newPassword.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = newPassword.chars().anyMatch(Character::isLowerCase);
        boolean hasDigitOrSymbol = newPassword.chars().anyMatch(c -> !Character.isLetter(c) && !Character.isWhitespace(c));
        if (!hasUpper || !hasLower || !hasDigitOrSymbol) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Admin password must include uppercase, lowercase, and a number or symbol");
        }
        admin.setPasswordHash(passwordEncoder.encode(newPassword));
        admin.incrementTokenVersion();
        userRepository.save(admin);
    }
}
