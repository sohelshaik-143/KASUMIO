-- =============================================================================
-- KASUMIO Gate 3 Remediation:
-- 1. Soft-archive columns on evidence to preserve dispute/decision history
-- 2. Exact EvidenceVersion reference on verification_decisions
-- =============================================================================

ALTER TABLE evidence
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE evidence
    ADD COLUMN archived_at TIMESTAMP NULL;

ALTER TABLE verification_decisions
    ADD COLUMN evidence_version_id BIGINT NULL;

ALTER TABLE verification_decisions
    ADD CONSTRAINT fk_vd_evidence_version
    FOREIGN KEY (evidence_version_id) REFERENCES evidence_versions(id);
