-- =============================================================================
-- KASUMIO Trust Engine Phase 1: Evidence Versioning, Append-Only Audit,
-- Independent Verifier System, Scoped Decisions & Disputes
-- =============================================================================

CREATE TABLE IF NOT EXISTS evidence_versions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    evidence_id BIGINT NOT NULL,
    version_number INT NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    evidence_url VARCHAR(1024) NOT NULL,
    evidence_type VARCHAR(50) NOT NULL,
    source_type VARCHAR(50) NOT NULL DEFAULT 'OTHER',
    commit_sha VARCHAR(64),
    sha256_hash VARCHAR(64) NOT NULL,
    contribution_declaration TEXT,
    is_current BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ev_ver_evidence FOREIGN KEY (evidence_id) REFERENCES evidence(id) ON DELETE CASCADE,
    CONSTRAINT uq_ev_ver_num UNIQUE (evidence_id, version_number)
);
CREATE INDEX idx_ev_ver_evidence_current ON evidence_versions(evidence_id, is_current);

CREATE TABLE IF NOT EXISTS evidence_audit_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    subject_ref VARCHAR(64) NOT NULL,
    evidence_id BIGINT,
    actor_ref VARCHAR(64) NOT NULL,
    actor_role VARCHAR(32) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    previous_status VARCHAR(64),
    new_status VARCHAR(64),
    reason TEXT,
    payload_json TEXT,
    prev_event_hash VARCHAR(64) NOT NULL,
    event_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_ev_audit_evidence ON evidence_audit_events(evidence_id, created_at);
CREATE INDEX idx_ev_audit_subject ON evidence_audit_events(subject_ref, created_at);

CREATE TABLE IF NOT EXISTS verifier_profiles (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,
    domain_specializations VARCHAR(512) NOT NULL,
    qualification_summary TEXT,
    coi_organizations VARCHAR(512),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    max_concurrent_cases INT NOT NULL DEFAULT 10,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_verifier_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS verification_cases (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    evidence_id BIGINT NOT NULL,
    evidence_version_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    assigned_verifier_id BIGINT,
    domain_tag VARCHAR(100) NOT NULL,
    review_tier VARCHAR(32) NOT NULL DEFAULT 'INITIAL',
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    trigger_reason VARCHAR(255) NOT NULL,
    coi_attested BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_vc_evidence FOREIGN KEY (evidence_id) REFERENCES evidence(id) ON DELETE CASCADE,
    CONSTRAINT fk_vc_version FOREIGN KEY (evidence_version_id) REFERENCES evidence_versions(id),
    CONSTRAINT fk_vc_student FOREIGN KEY (student_id) REFERENCES students(id),
    CONSTRAINT fk_vc_verifier FOREIGN KEY (assigned_verifier_id) REFERENCES users(id)
);
CREATE INDEX idx_vc_status_domain ON verification_cases(status, domain_tag);
CREATE INDEX idx_vc_verifier_status ON verification_cases(assigned_verifier_id, status);

CREATE TABLE IF NOT EXISTS verification_decisions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    case_id BIGINT NOT NULL,
    verifier_id BIGINT NOT NULL,
    decision VARCHAR(32) NOT NULL,
    scope TEXT NOT NULL,
    limitations TEXT NOT NULL,
    rationale TEXT NOT NULL,
    verification_level VARCHAR(32) NOT NULL DEFAULT 'L3_INDEPENDENTLY_REVIEWED',
    expires_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_vd_case FOREIGN KEY (case_id) REFERENCES verification_cases(id),
    CONSTRAINT fk_vd_verifier FOREIGN KEY (verifier_id) REFERENCES users(id)
);
CREATE INDEX idx_vd_case ON verification_decisions(case_id, created_at);

CREATE TABLE IF NOT EXISTS evidence_disputes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    case_id BIGINT NOT NULL,
    evidence_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    original_verifier_id BIGINT,
    second_case_id BIGINT,
    reason TEXT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    resolution_note TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP NULL,
    CONSTRAINT fk_ed_case FOREIGN KEY (case_id) REFERENCES verification_cases(id),
    CONSTRAINT fk_ed_evidence FOREIGN KEY (evidence_id) REFERENCES evidence(id) ON DELETE CASCADE,
    CONSTRAINT fk_ed_student FOREIGN KEY (student_id) REFERENCES students(id)
);
CREATE INDEX idx_ed_evidence_status ON evidence_disputes(evidence_id, status);
