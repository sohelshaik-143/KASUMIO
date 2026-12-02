-- =============================================================================
-- Migration V22: Admin Multi-Step Session, WebAuthn Passkeys, and Face Adapter
-- Standard ANSI SQL compatible with MySQL, PostgreSQL, and H2.
-- =============================================================================

CREATE TABLE IF NOT EXISTS admin_sessions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    jti VARCHAR(128) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    amr VARCHAR(255) NOT NULL,
    issued_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP NOT NULL,
    absolute_expires_at TIMESTAMP NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    revoked_at TIMESTAMP NULL,
    revocation_reason VARCHAR(255) NULL,
    CONSTRAINT fk_as_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX idx_admin_sessions_user_revoked ON admin_sessions (user_id, revoked);

CREATE TABLE IF NOT EXISTS admin_webauthn_credentials (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    credential_id VARCHAR(512) NOT NULL UNIQUE,
    public_key_spki TEXT NOT NULL,
    algorithm VARCHAR(32) NOT NULL,
    sign_count BIGINT NOT NULL DEFAULT 0,
    label VARCHAR(128) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_at TIMESTAMP NULL,
    CONSTRAINT fk_awc_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS admin_auth_challenges (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    challenge VARCHAR(255) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    purpose VARCHAR(64) NOT NULL,
    challenge_prompt VARCHAR(128) NULL,
    expires_at TIMESTAMP NOT NULL,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_aac_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS admin_face_enrollments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,
    encrypted_embedding TEXT NOT NULL,
    consent_granted BOOLEAN NOT NULL DEFAULT FALSE,
    consent_version VARCHAR(32) NOT NULL,
    consented_at TIMESTAMP NOT NULL,
    retention_expires_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_afe_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
