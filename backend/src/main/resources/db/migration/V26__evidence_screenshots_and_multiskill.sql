-- =============================================================================
-- KASUMIO V26: Evidence Screenshot Persistence & Multi-Skill Evidence Support
-- =============================================================================

ALTER TABLE evidence
    ADD COLUMN screenshot_key VARCHAR(255) NULL;

ALTER TABLE evidence_versions
    ADD COLUMN screenshot_key VARCHAR(255) NULL;

CREATE TABLE IF NOT EXISTS evidence_skills (
    evidence_id BIGINT NOT NULL,
    skill_id BIGINT NOT NULL,
    PRIMARY KEY (evidence_id, skill_id),
    CONSTRAINT fk_es_evidence FOREIGN KEY (evidence_id) REFERENCES evidence(id) ON DELETE CASCADE,
    CONSTRAINT fk_es_skill FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE RESTRICT
);

INSERT INTO evidence_skills (evidence_id, skill_id)
SELECT id, skill_id FROM evidence;
