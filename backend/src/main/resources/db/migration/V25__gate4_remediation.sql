-- =============================================================================
-- KASUMIO Gate 4 Remediation:
-- Optimistic locking version column on verification_cases
-- =============================================================================

ALTER TABLE verification_cases
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
