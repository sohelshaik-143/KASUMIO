-- =============================================================================
-- Migration V20: Security Foundation Hardening
-- Adds token_version for immediate JWT revocation on suspension/role change
-- =============================================================================

ALTER TABLE users
    ADD COLUMN token_version INT NOT NULL DEFAULT 0;
