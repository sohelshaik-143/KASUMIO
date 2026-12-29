# KASUMIO Trust Engine & Evidence Verification System — Architecture Audit & Revised Design

> **Audit Mode**: Read-only codebase inspection (no source code, migrations, or dependencies modified).  
> **Scope**: Full-stack inspection of `backend/` (Java 17 / Spring Boot 3.3.5), `frontend/` (React 18 / Vite 5), Flyway migrations (`V1`–`V22`), CI/CD (`.github/workflows/ci.yml`), deployment (`Dockerfile`, `render.yaml`, `docker-compose.yml`), and the **Human Verification System** (`VERIFIER` role) extension.

---

## PART A: Audit of the Existing Project

### A1. Current Architecture Overview

KASUMIO is a **modular monolith** built with:
- **Backend**: Spring Boot 3.3.5 (`backend/pom.xml`), Java 17 target in `pom.xml` (though `backend/Dockerfile` and `.github/workflows/ci.yml` build/run with Temurin JDK 21), Spring Security (stateless JWT for users; multi-step HttpOnly cookie + WebAuthn/TOTP/Face + CSRF + IP allowlist for Admin), Spring Data JPA, MySQL 8.0 (`application-prod.yml`), Flyway (`V1`–`V22`), and SpringDoc OpenAPI.
- **Backend Modules** (`backend/src/main/java/com/kasumio/`): 16 top-level packages: `action`, `admin`, `agent`, `assessment`, `auth`, `common`, `config`, `connection`, `discovery`, `evidence`, `goal`, `opportunity`, `organization`, `skill`, `student`, `user`.
  - Architectural boundaries are enforced by `ArchitectureBoundaryTest.java` (ArchUnit): `com.kasumio.admin..` cannot access domain repositories directly, and domain modules cannot depend on `com.kasumio.admin.web..` or `com.kasumio.admin.internal..`.
- **Frontend**: React 18.3.1, React Router v6, Tailwind CSS, Axios (`frontend/src/api/client.js`), Vite 5.4.9, Vitest 2.1.9, Playwright 1.63.0. Separate lazy-loaded portals under `App.jsx`: Student (`/student/*`, `/evidence`, `/career-goals`), Recruiter (`/recruiter/*`), and Admin (`/admin/*`, `/admin/login`).
- **Deployment Target**: `render.yaml` deploys the backend Docker container on Render **free tier (512 MB RAM)** (`UseSerialGC`, `MaxRAMPercentage=70.0`), with `FACE_VERIFICATION_ENABLED=false` and `CODE_EXECUTION_ENABLED=false`. Frontend is configured for Vercel (`https://kasumio.vercel.app`).

---

### A2. Feature Inventory

| Domain / Capability | Status | Evidence (Files / Tables) |
|---|---|---|
| **Auth & Roles (`STUDENT`, `RECRUITER`, `ADMIN`)** | ALREADY IMPLEMENTED | `user/Role.java`, `user/User.java`, `auth/SecurityConfig.java`, `auth/JwtTokenProvider.java`, `auth/StartupSecurityValidator.java` |
| **Dedicated `VERIFIER` Role & Qualifications** | NOT IMPLEMENTED | `user/Role.java` only has `STUDENT`, `RECRUITER`, `ADMIN`. No verifier profile, domain specialization, or COI tables exist. |
| **Admin Fine-Grained RBAC & Audit Log** | ALREADY IMPLEMENTED | `admin/internal/rbac/AdminRole.java`, `AdminPermission.java`, `AdminRbacSeeder.java`, `admin/audit/AdminAuditLog.java`, `AdminAuditService.java`, `V21__admin_foundation_and_features.sql` |
| **Evidence Submission (URL-based)** | ALREADY IMPLEMENTED | `evidence/Evidence.java`, `EvidenceController.java`, `EvidenceService.java`, `evidence` table (`V1__init.sql`). Stores `title`, `description`, `evidence_url`, `evidence_type` (`PROJECT`, `CERTIFICATE`, `PUBLICATION`, `OTHER`). |
| **Evidence Hashing, Versioning & Provenance** | NOT IMPLEMENTED | `evidence` table has no SHA-256 hash, commit SHA, fork/origin metadata, issuer registry, or personal contribution declaration. |
| **Evidence Verification (Legacy + Request Flow)** | PARTIALLY IMPLEMENTED | Two parallel flows exist: `VerificationController` (`/api/evidence/{id}/verify`) + `verifications` table (`@OneToOne` with `evidence`), AND `VerificationRequestController` (`/api/recruiter/verifications/*`) + `verification_requests` table. Both grant verification authority to `RECRUITER` and `ADMIN`. |
| **Verification Levels (L1/L2/L3) & Disputes** | NOT IMPLEMENTED | `VerificationStatus.java` only has `UNVERIFIED`, `REQUESTED`, `VERIFIED`, `REJECTED`, `EXPIRED`. No L1/L2/L3, no dispute/appeal workflow. |
| **Trusted Connection & Granular Disclosure** | ALREADY IMPLEMENTED | `connection/TrustedConnection.java`, `TrustedConnectionController.java`, `trusted_connections` table (`V5`). Supports `shareFullName`, `shareEmail`, `shareBio`, `shareUniversity`, `shareGraduationYear`. |
| **Skill Taxonomy, Aliases & Gap Analysis** | ALREADY IMPLEMENTED | `skill/Skill.java`, `discovery/SkillAlias.java`, `SkillRelationship.java`, `GapAnalysisService.java`, `CareerIntelligenceService.java` |
| **Assessment Engine & Recruiter Builder** | ALREADY IMPLEMENTED | `assessment/Assessment.java`, `AssessmentAttempt.java`, `AssessmentBuilderController.java`, `AssessmentController.java`, `V12`, `V17`, `V19`. |
| **Sandboxed Code Execution** | PARTIALLY IMPLEMENTED | `assessment/judge/ExternalHttpCodeJudge.java` (Judge0 adapter) exists, **but** `IsolatedCodeExecutionEngine.java` falls back to local `ProcessBuilder` in temp dir when `ExternalHttpCodeJudge` is unconfigured. Disabled in prod (`CODE_EXECUTION_ENABLED=false`). |
| **AI Evaluation Engine** | PARTIALLY IMPLEMENTED (STUB) | `assessment/evaluation/AiEvaluationEngine.java` is a **rule-based heuristic stub** (e.g., `wordCount >= 30`) that hardcodes `0.95` confidence; no real LLM provider is called. |
| **Technical Defence (Explain/Modify/Debug)** | NOT IMPLEMENTED | No project-specific adaptive defence session or `technical_defence_record` exists. |
| **GitHub OAuth & Repo Inspection** | NOT IMPLEMENTED | No GitHub OAuth client, token storage, or GitHub REST/GraphQL integration exists. |
| **Admin Portal & Safety Cases** | ALREADY IMPLEMENTED | `admin/web/*`, `AdminCaseController.java`, `SafetyCase.java`, `SafetyCaseAttachment.java`, `frontend/src/admin/*`. |
| **Backend Unit/Integration Tests** | REQUIRES VERIFICATION | 24+ test classes exist in `backend/src/test/java/com/kasumio/` (including `ArchitectureBoundaryTest`, `VerificationSecurityTest`, `AssessmentIntegrityTest`). Could not execute locally because `JAVA_HOME` (`C:\Java\jdk-21.0.4+7`) is missing in this shell. |
| **Frontend Unit Tests** | ALREADY IMPLEMENTED | `npm test` (Vitest) ran and passed: 2 test files (`client.test.js`, `adminApi.test.js`), 10/10 tests passed. |

---

### A3. Database and Authentication Analysis

1. **Migration Health & Schema Drift**:
   - Production uses MySQL 8.0 + Flyway (`V1` through `V22`, `ddl-auto: validate` in `application-prod.yml`).
   - Default/test profile (`application.yml`) sets `flyway.enabled: false`, `jpa.hibernate.ddl-auto: update`, and initializes H2 using `schema-test.sql` + `data-test.sql`.
   - **Significant Drift Found**: `schema-test.sql` is out of sync with Flyway `V1`–`V22`. For example, `schema-test.sql` defines `connection_requests` instead of `trusted_connections` (`V5`), and is missing `V22` tables (`admin_sessions`, `admin_webauthn_credentials`, `admin_auth_challenges`, `admin_face_enrollments`), `opportunity_saved`, `technology_candidates`, `recommendations`, `career_action_history`, and `outcome_decision_traces`. Hibernate `ddl-auto: update` silently patches H2 during tests, masking Flyway migration errors until production deployment.
2. **Authentication & Authorization**:
   - **Standard Users (`STUDENT`, `RECRUITER`)**: Stateless JWT (`JwtTokenProvider.java`) signed with HMAC-SHA, 24h expiry (`86400000 ms`), stored in browser `localStorage` (`kasumio_token` in `frontend/src/api/client.js`). `User.tokenVersion` supports token revocation.
   - **Admin (`ADMIN`)**: `StartupSecurityValidator.java` **enforces at most ONE `ADMIN` account** matching `ADMIN_OWNER_EMAIL` (crashes startup if `admins.size() > 1`). Admin login uses multi-step auth (password + WebAuthn/TOTP/Recovery/Face), `ADMIN_SESSION` JWT in HttpOnly cookie, `AdminSession` DB tracking, `AdminFirewallFilter`, and `CookieCsrfTokenRepository`.
   - **Key Implication for `VERIFIER`**: `VERIFIER` **cannot** be implemented as `Role.ADMIN` because `StartupSecurityValidator` forbids >1 `ADMIN` account and admin auth requires owner-level WebAuthn/firewall policies.

---

### A4. Reusable Functionality to Extend Rather Than Duplicate

- **`com.kasumio.user.User` & `JwtTokenProvider`**: Extend `Role` enum with `VERIFIER` rather than creating a separate verifier identity table.
- **`com.kasumio.admin.audit.AdminAuditLog` / `AdminAuditService` pattern**: Reuse the append-only audit log design (actor, role, action, target_type, target_id, reason, previous_state_json, new_state_json, correlation_id, outcome) for a domain-wide `evidence_audit_events` table (respecting ArchUnit boundaries so domain modules don't depend on `admin.internal`).
- **`com.kasumio.connection.TrustedConnection`**: Extend its granular consent booleans (`shareFullName`, `shareEmail`, etc.) for candidate-controlled evidence disclosure to recruiters.
- **`com.kasumio.evidence.Evidence` & `VerificationRequest`**: Extend `Evidence` (with versioning/hash/provenance) and consolidate the two verification flows (`Verification` + `VerificationRequest`) rather than building a third parallel verification system.
- **`com.kasumio.assessment.judge.ExternalHttpCodeJudge` & `EvaluationLayers`**: Reuse `Layer1ExecutionFacts` / `Layer2DeterministicMarks` / `Layer3AiSuggestions` separation, while replacing the `AiEvaluationEngine` stub and disabling local `ProcessBuilder` fallback.
- **`com.kasumio.admin.internal.outbox.OutboxJob`**: Reuse the transactional outbox pattern for async notifications and background verification jobs.

---

### A5. Missing Functionality Relative to Specification

1. **Layer 1 (Identity Assurance)**: No email verification workflow, no GitHub OAuth, no candidate-to-assessment binding record, no structured `identity_assurance_record`.
2. **Layer 2 (Evidence Provenance)**: No GitHub repo/commit/PR/fork inspection, no personal contribution declarations, no issuer registry or certificate verification URL validation.
3. **Layer 3 (Integrity Verification)**: No SHA-256 content hashing, no immutable evidence versions (edits currently overwrite `Evidence` in place; deletes remove `Verification` and `Evidence`), no append-only evidence audit trail.
4. **Layer 4 (Practical Capability)**: No isolated sandbox running in prod (`CODE_EXECUTION_ENABLED=false`), no equivalent task variants, no rubric-based project modification tasks.
5. **Layer 5 (Technical Defence)**: Completely absent (no Explain/Justify/Modify/Debug/Defend flow).
6. **Layer 6 (Evidence Trust Record)**: No consolidated per-claim Evidence Trust Report showing scope, limitations, AI vs human separation, and dispute status.
7. **Human Verification System (`VERIFIER`)**: No `VERIFIER` role, no verifier qualifications/domain specializations, no conflict-of-interest declarations, no risk-based review routing, no scoped decision model (`VERIFIED`, `NOT_ESTABLISHED`, `NEEDS_MORE_EVIDENCE`, `ESCALATED`, `DISPUTED`), no Verifier Dashboard, and no dispute/appeal workflow.

---

### A6. Security, Privacy, and Technical-Debt Risks in CURRENT Code

1. **Unauthenticated Exposure of Case Attachments (`/uploads/**`)**: `SecurityConfig.java` (line 109) sets `.requestMatchers("/uploads/**").permitAll()`, and `WebMvcConfig.java` serves the entire `uploads/` directory — which contains both `avatars/` and `case-attachments/` (`SafetyCaseAttachment` files). Anyone with a attachment URL/UUID can download confidential Trust & Safety case attachments without authentication.
2. **IDOR in `EvidenceService.getEvidenceById(Long id)`**: `EvidenceController` allows `hasAnyRole('STUDENT', 'RECRUITER', 'ADMIN')`, and `EvidenceService.getEvidenceById` (lines 83–94) only blocks `STUDENT` from viewing another student's evidence. **Any authenticated `RECRUITER` (even `PENDING` or unapproved org) can fetch any student's evidence by ID.**
3. **Mutating & Deleting Verified Evidence**: `EvidenceService.updateEvidence` allows students to edit `evidenceUrl`, `title`, `description`, and `skill` **after** verification without invalidating `Verification`. `deleteEvidence` hard-deletes `Verification`, `VerificationRequest`, and `Evidence`, destroying audit history.
4. **Separation of Duties Violation**: `SecurityConfig` (lines 137–138) and `VerificationController` grant `RECRUITER` and `ADMIN` direct evidence verification authority (`POST /api/evidence/{id}/verify`), allowing recruiters to self-verify applicants for their own jobs.
5. **Unsafe Local Code Execution Fallback**: `IsolatedCodeExecutionEngine.java` executes untrusted candidate code via `ProcessBuilder` on the application host when `ExternalHttpCodeJudge` is unconfigured and `enabled=true`. Regex-based `validateCodeSafety()` is trivially bypassable in Java/Python/JS.
6. **Fabricated AI Confidence Score**: `AiEvaluationEngine.java` (line 108) is a deterministic word-count/test-count heuristic that hardcodes `0.95` confidence — violating Trust Principle 14.
7. **Public Candidate Discovery Endpoint**: `SecurityConfig.java` (line 126) has `GET /api/discovery/candidates` as `permitAll()`, contradicting the comment on line 139 stating candidate discovery requires authentication.
8. **CORS Header Mismatch for CSRF**: `SecurityConfig.corsConfigurationSource()` (line 183) omits `X-XSRF-TOKEN` from `allowedHeaders`, which can break cross-origin admin CSRF-protected requests from Vercel to Render.
9. **Biometric / Proctoring Friction vs Spec**: `ProctoredDevicePermissionCard.jsx` mandates webcam & screen recording permissions in assessments, and `AdminFaceEnrollment` exists in `admin/internal/face/`, conflicting with Section 12's data-minimization and accessibility principles.
10. **H2 Dependency Scope in `pom.xml`**: `com.h2database:h2` (lines 106–109) lacks `<scope>test</scope>`, bundling H2 into the production JAR.

---

## PART B: Critical Challenge of This Specification

### B1. Six-Layer Trust Stack vs Current Architecture
The six-layer Trust Stack is a **conceptual architecture**, not a mandate for six separate Spring Boot modules or six database layers.
- **Layers 1 (Identity), 2 (Provenance), 3 (Integrity)** are tightly coupled metadata concerns around `User` and `Evidence` — they belong in the existing `auth`/`user` and `evidence` modules, not 3 new microservices/modules.
- **Layer 4 (Practical Capability)** already has `assessment`, **except** sandboxed code execution (`ExternalHttpCodeJudge`) is genuinely new external infrastructure (cannot run inside the 512 MB Render container).
- **Layer 5 (Technical Defence)** is a stateful, interactive workflow — **DEFER** from Phase 1 until Evidence Foundation and Sandboxed Assessment are stable.
- **Layer 6 (Evidence Trust Record)** should be a **generated read model (DTO/view)** assembled from `Evidence`, `EvidenceVersion`, `VerificationDecision`, `AssessmentAttempt`, and `DisputeRecord`, **not** a stored snapshot table that goes stale.

### B2. Misleading Interpretations of L1 / L2 / L3
Attaching `L1` / `L2` / `L3` to a *candidate* creates three serious risks:
1. **Quality Ladder Illusion**: Recruiters will treat `L3 > L2 > L1` as a candidate ranking score rather than *verification method depth*.
2. **"L1 Verified" Misreading**: Candidates with L1 (email + basic integrity check) may be misread as "identity verified" or "skill verified."
3. **Pay-to-Play & Access Bias**: If L3 requires human verifiers and is limited by cost/capacity, candidates from well-funded institutions or employer-sponsored pipelines gain an unfair L3 badge over equally skilled candidates stuck at L2.
- **Fix**: Never attach L1/L2/L3 to a candidate profile. Attach verification tier **per claim + scope + expiry date**, using plain-language labels (`SELF_REPORTED`, `SOURCE_CHECKED`, `ASSESSMENT_DEMONSTRATED`, `INDEPENDENTLY_REVIEWED`) with mandatory scope & limitation text.

### B3. Separating Authenticity, Provenance, Integrity, Capability, and Proficiency
A single `VerificationStatus` enum (`UNVERIFIED`, `VERIFIED`, `REJECTED`, etc.) conflates orthogonal facts: a genuine certificate (authentic) can be for an unrelated skill (not capable); a copied GitHub repo has intact SHA-256 (integrity) but failed authorship (provenance).
- **Fix**: Record four separate dimensions per evidence claim:
  1. **Integrity**: `HASH_RECORDED` / `INTACT` / `MODIFIED_SINCE_CAPTURE` / `UNAVAILABLE`
  2. **Provenance**: `SELF_DECLARED` / `SOURCE_CORROBORATED` / `TEAM_CONTRIBUTION_DECLARED` / `SOURCE_UNAVAILABLE`
  3. **Capability**: `NOT_ASSESSED` / `DEMONSTRATED_IN_SCOPE` / `NOT_ESTABLISHED`
  4. **Review Status**: `UNREVIEWED` / `PENDING_REVIEW` / `VERIFIED` / `NEEDS_MORE_EVIDENCE` / `DISPUTED` / `EXPIRED`
- **No stored numeric trust score or combined proficiency %** is introduced.

### B4. AI-Assisted Analysis Bias, False Positives & Unjustified Confidence
Current `AiEvaluationEngine.java` already demonstrates the danger: a stub returning `0.95` confidence. When real LLMs are added:
- **Risks**: Flagging tutorial/Spring Initializr boilerplate as "copied"; penalizing AI-assisted code or non-native English explanations; reviewer anchoring bias; prompt injection hidden in candidate READMEs/code comments; third-party data leakage of candidate code; non-reproducibility.
- **Controls Now (Phase 1/5)**:
  - **Zero confidence percentages** in UI or DB.
  - **Raw evidence & deterministic facts shown BEFORE AI summary** in the Verifier/Recruiter UI to counter anchoring bias.
  - **Evidence-cited findings only** (file/line or test ID references) + model/prompt-version logging.
  - **Track reviewer override rate** (how often human verifiers disagree with AI flags).
  - **Defer** automated LLM code-similarity flagging until real evaluation datasets exist to measure false-positive rates.

### B5. Minimal Phase 1 Database Design
The spec lists 21 proposed entities (`candidate_identity`, `evidence_record`, `evidence_source`, `evidence_provenance`, `evidence_integrity_record`, etc.). Creating all 21 in Phase 1 is **severely over-engineered**.
- **Reuse**: `users` (identity), `students` (profile), `skills` (taxonomy), `trusted_connections` (consent/disclosure), `assessments`/`assessment_attempts` (practical capability).
- **Minimal New Phase 1 Tables (6 tables)**:
  1. `evidence_versions` (immutable snapshots of `evidence` with `version_number`, `sha256_hash`, `commit_sha`, `source_type`, `provenance_metadata_json`, `contribution_declaration`)
  2. `evidence_audit_events` (append-only event log + status transition history)
  3. `verifier_profiles` (user_id FK, domain specializations, active status, COI metadata)
  4. `verification_cases` (links `evidence_id` + `evidence_version_id` to `assigned_verifier_id`, risk/scope trigger, status)
  5. `verification_decisions` (append-only verifier decisions: `VERIFIED`, `NOT_ESTABLISHED`, `NEEDS_MORE_EVIDENCE`, `ESCALATED`, with scope, limitations, rationale)
  6. `evidence_disputes` (candidate challenges, reason, routed to second verifier, resolution)
- **Defer**: `technical_defence_record`, `ai_analysis_record` (until real AI provider), `issuer_registry` (start with config/enum until volume justifies DB table), `candidate_identity` (reuse `users`), `verification_level` table (derive per-claim from latest valid decision/assessment).

### B6. Security, Privacy & DPDP Act 2023 Assessment
- **SSRF Risk**: Fetching candidate-supplied verification URLs (certificates, live demos) from the backend invites SSRF against internal metadata (`169.254.169.254`) or private IPs. **Control**: Strict URL allowlist/DNS resolution check blocking RFC1918/loopback/link-local, no redirects to private IPs, size/timeout caps — or defer automated URL fetching to a dedicated isolated egress proxy.
- **IDOR & Disclosure**: Fix `EvidenceService.getEvidenceById` immediately; enforce candidate-controlled disclosure (extending `TrustedConnection` or per-evidence visibility).
- **GitHub OAuth**: Prefer a **GitHub App** with read-only `metadata` + `contents` (only on user-selected repos) over broad `repo` OAuth scope. Encrypt OAuth tokens at rest (AES-GCM via app key) and never log tokens.
- **DPDP Act 2023 Erasure vs Append-Only Audit Logs**: Hard-deleting audit rows breaks integrity; retaining PII in audit logs violates DPDP erasure rights. **Control**: Store **pseudonymous `subject_ref` (UUID/hash)** in `evidence_audit_events` rather than email/name, and delete/crypto-shred the mapping in `users`/`students` on erasure request.
- **Tamper Evidence**: DB `REVOKE UPDATE, DELETE` is only effective if the app DB user is not the schema owner. Add SHA-256 hash-chaining (`prev_event_hash`, `event_hash`) on `evidence_audit_events` for application-level tamper detection.
- **Upload Security**: Remove `/uploads/**` `permitAll()`, serve case attachments & evidence files through authenticated controller endpoints with ownership/role checks, MIME/magic-byte validation (`ImageSecurityValidator` already exists for images), and strict size limits.

### B7. Over-Engineered, Contradictory, or Unsafe Parts of the Spec
1. **Internal Contradiction on Biometrics**: Spec Section 12 says "Avoid collecting government ID, biometrics, webcam recordings", yet existing `ProctoredDevicePermissionCard.jsx` mandates webcam/screen capture and `AdminFaceEnrollment` exists. Must explicitly disable/make optional webcam proctoring for candidates.
2. **21 Tables for Phase 1**: Over-engineered; 6 new tables + reusing existing tables covers Phase 1 cleanly.
3. **Blockchain Mention**: Even as a caveat ("No blockchain unless..."), remove it completely; hash-chained append-only audit logs suffice.
4. **Verifier Operational Bottleneck**: Requiring human review for routine claims will stall the platform. Risk-based routing (L1 automated, L2 assessment-driven, L3 human review only for disputes, high-impact claims, or anomalies) is mandatory.

---

### Answers to Mandatory Audit Questions (H1–H10: Human Verification System)

1. **H1. Does an appropriate reviewer or admin role already exist?**  
   **No.** `Role.java` only has `STUDENT`, `RECRUITER`, `ADMIN`. `StartupSecurityValidator` restricts `ADMIN` to a single owner account, and `VerificationService` currently lets `RECRUITER` and `ADMIN` verify evidence (a conflict of interest). Classification: **BUILD NEW** (`Role.VERIFIER`).
2. **H2. Can existing RBAC support a separate `VERIFIER` role?**  
   **Yes, partially.** `SecurityConfig` + `@PreAuthorize` can enforce `hasRole('VERIFIER')`. The existing `AdminRole`/`AdminPermission` tables are tightly coupled to `admin` and `AdminFirewallFilter`. Keep `VERIFIER` as a top-level `Role.VERIFIER` with its own `verifier_profiles` qualification/domain table. Classification: **EXTEND** (`Role` + `SecurityConfig`).
3. **H3. What existing tables or services can be reused?**  
   `users` (auth/identity), `skills` (domain expertise tags), `evidence` + `verification_requests` (consolidated), `assessments` + `assessment_attempts` (inspecting practical results), `outbox_jobs` (notifications), and the `AdminAuditLog` pattern. Classification: **REUSE**.
4. **H4. What genuinely new entities are required?**  
   `verifier_profiles`, `verification_cases`, `verification_decisions`, `evidence_disputes`, `evidence_versions`, `evidence_audit_events`. Classification: **BUILD NEW**.
5. **H5. How should reviewer qualifications be stored?**  
   In `verifier_profiles` (linked 1:1 to `users` where `role = VERIFIER`) plus a `verifier_domain_skills` join table (or JSON/normalized mapping to `skills` domains like `JAVA_BACKEND`, `FRONTEND`, `DATABASE`, `AI_ML`, `CYBERSECURITY`), storing `qualification_summary`, `active`, `max_concurrent_cases`, and `coi_organizations`. Classification: **BUILD NEW**.
6. **H6. How should review cases be assigned?**  
   Domain-matched, workload-balanced queue: filter active verifiers whose authorized domain matches the claim's skill category, exclude any verifier with a COI (same organization, past co-author, or self), and assign to the lowest-active-case verifier (or allow claim-from-queue within authorized domain). Classification: **BUILD NEW**.
7. **H7. How should conflicts of interest be handled?**  
   Hard backend guards: (a) verifier `user_id != candidate.user_id`; (b) verifier `organization_id` != target opportunity/requester `organization_id`; (c) mandatory COI attestation before opening a case; (d) ability to recuse/reassign. Classification: **BUILD NEW**.
8. **H8. How should second reviews and appeals work?**  
   Candidate submits `evidence_disputes` -> creates/routes a new `verification_cases` record with `review_tier = SECOND_REVIEW` -> excludes `original_verifier_id` -> assigned to a senior/different qualified `VERIFIER` -> final decision appended to `verification_decisions` and `evidence_audit_events`. Classification: **BUILD NEW**.
9. **H9. How can the system prevent unauthorised reviewer access?**  
   `@PreAuthorize("hasRole('VERIFIER')")` + service-layer check verifying `verification_cases.assigned_verifier_id == currentUser.id` (or domain-eligible queue preview with masked PII before assignment) + never exposing `/api/admin/**` or unrequested private candidate evidence. Classification: **EXTEND** (`SecurityConfig`) + **BUILD NEW** (case-scoped authorization).
10. **H10. What should be included in Phase 1 and what should be deferred?**  
    **Phase 1**: `Role.VERIFIER`, `verifier_profiles`, `verification_cases`, `verification_decisions`, `evidence_disputes`, `evidence_versions`, `evidence_audit_events`, basic Verifier Dashboard (queue, inspect evidence/assessment, record scoped decision, dispute routing).  
    **Defer**: Automated AI pre-screening summaries, Technical Defence live sessions, paid verification tiers, and automated GitHub repo cloning. Classification: **DEFER** (advanced features) / **BUILD NEW** (Phase 1 core).

---

### Consolidated Part B Recommendations Table

| ID | Area | Recommendation | Classification | Reason | Trade-off | Priority | Evidence from Part A |
|---|---|---|---|---|---|---|---|
| **B-01** | Security / Uploads | Remove `/uploads/**` `permitAll()` and serve case attachments via authenticated endpoint | EXTEND | Confidential `case-attachments/` are currently world-readable | Requires frontend to pass auth/signed URLs for attachments | **Critical** | `SecurityConfig.java:109`, `WebMvcConfig.java` |
| **B-02** | Security / IDOR | Enforce relationship/case authorization in `EvidenceService.getEvidenceById` | EXTEND | Any recruiter (even `PENDING`) can read any student's evidence by ID | Slight query overhead to check connection/case | **Critical** | `EvidenceService.java:82-94` |
| **B-03** | Integrity | Make verified evidence immutable; edits create a new `evidence_versions` row & invalidate prior verification | BUILD NEW | Currently `updateEvidence` mutates verified evidence; `deleteEvidence` erases history | Students must re-verify after editing verified items | **Critical** | `EvidenceService.java:96-135` |
| **B-04** | Human Verification | Add `Role.VERIFIER` and remove verification authority from `RECRUITER` & `ADMIN` | BUILD NEW | `RECRUITER` has hiring COI; `ADMIN` is single-owner (`StartupSecurityValidator`) | Requires seeding/onboarding dedicated verifiers | **Critical** | `Role.java`, `StartupSecurityValidator.java:103`, `VerificationService.java` |
| **B-05** | AI Honesty | Remove hardcoded `0.95` confidence in `AiEvaluationEngine` and disable fake AI scores | EXTEND | Rule-based stub fabricates `0.95` confidence, violating Principle 14 | Removes numeric confidence from UI until real evals exist | **High** | `AiEvaluationEngine.java:108` |
| **B-06** | Code Sandbox | Disable local `ProcessBuilder` fallback in `IsolatedCodeExecutionEngine`; require external judge | EXTEND | Local `ProcessBuilder` + regex filter is unsafe for untrusted code | Coding execution unavailable unless `ExternalHttpCodeJudge` is configured | **High** | `IsolatedCodeExecutionEngine.java:115-154`, `render.yaml:29` |
| **B-07** | DB / Migrations | Reconcile `schema-test.sql` with Flyway `V1`–`V22` or run Flyway in tests | EXTEND | `schema-test.sql` has drifted from `V1`–`V22`, masked by `ddl-auto: update` | Test startup slightly slower if running Flyway | **High** | `application.yml:23,37`, `schema-test.sql` |
| **B-08** | Verification Model | Separate Integrity, Provenance, Capability, and Review Status per claim; drop candidate-level L1/L2/L3 score | BUILD NEW | Single enum conflates authenticity, provenance, and skill; L1/L2/L3 implies talent ladder | Slightly richer UI badge/drawer needed | **High** | `VerificationStatus.java`, `EvidenceIntelligenceService.java` |
| **B-09** | Audit & Privacy | Add `evidence_audit_events` with SHA-256 hash-chaining and pseudonymous `subject_ref` (DPDP 2023) | BUILD NEW | Enables tamper-evident history while allowing PII erasure in `users`/`students` | Extra indirection when resolving erased users | **High** | `AdminAuditLog.java` (reusable pattern) |
| **B-10** | Trust Record | Implement Evidence Trust Record as a **generated read model** (DTO), not a stored table | REUSE / EXTEND | Avoids stale snapshots when disputes or new versions occur | Assembled at query time across 3–4 tables | **Medium** | `EvidenceResponse`, `AssessmentResultDto` |
| **B-11** | Privacy / Proctoring | Make webcam/screen-recording optional in `ProctoredDevicePermissionCard.jsx` | EXTEND | Mandatory webcam/screen capture conflicts with Section 12 & accessibility | Relies on telemetry/hidden tests instead of video | **Medium** | `ProctoredDevicePermissionCard.jsx:27` |
| **B-12** | CORS / Security | Add `X-XSRF-TOKEN` to `SecurityConfig` CORS `allowedHeaders` and remove `h2` from runtime JAR | EXTEND | `client.js` sends `X-XSRF-TOKEN`; H2 is currently in compile scope | None | **Medium** | `SecurityConfig.java:183`, `pom.xml:106` |
| **B-13** | GitHub Integration | Use GitHub App (least-privilege) for public/selected repos; record inaccessible repos as `UNAVAILABLE` | DEFER (Phase 3) | Requires OAuth/App registration, token encryption, and rate-limit handling | Provenance relies on candidate declarations in Phase 1 | **Medium** | Not implemented |
| **B-14** | Technical Defence | Defer interactive Explain/Modify/Debug/Defend sessions | DEFER (Phase 5) | Depends on Evidence Foundation, Verifier workflow, and AI/Sandbox stability | Phase 1 relies on practical assessments + verifier questions | **Low** | Not implemented |
| **B-15** | Issuer Registry | Defer `issuer_registry` DB table; start with static/config allowlist if needed | DEFER | Premature for Phase 1; manual verifier check suffices initially | Manual issuer checks in Phase 1 | **Low** | Not implemented |

---

## PART C: Revised Design (Only What Survived Part B)

### C1. Six-Layer Trust Stack Mapping

| Layer | Classification | Phase | Implementation Target |
|---|---|---|---|
| **1. Identity Assurance** | REUSE / EXTEND | Phase 1 | Reuse `users`, `students`, `JwtTokenProvider`; add `Role.VERIFIER`; defer GitHub OAuth to Phase 3. |
| **2. Evidence Provenance** | BUILD NEW (Minimal) | Phase 1 (Decl.) / Phase 3 (GitHub) | Phase 1: `evidence_versions.contribution_declaration` + `source_type`. Phase 3: GitHub App API sync. |
| **3. Integrity Verification** | BUILD NEW | Phase 1 | `evidence_versions` (SHA-256 hash, commit SHA, immutable snapshot) + `evidence_audit_events` (hash-chained). |
| **4. Practical Capability** | REUSE / EXTEND | Phase 1 (Config) / Phase 4 (Judge) | Reuse `assessment` module; disable unsafe local `ProcessBuilder`; use `ExternalHttpCodeJudge` when enabled. |
| **5. Technical Defence** | DEFER | Phase 5 | Deferred until Phase 1–4 are verified in production. |
| **6. Evidence Trust Record** | BUILD NEW (Read Model) | Phase 1 / Phase 2 | Generated DTO assembling per-claim dimensions, scope, limitations, verifier decision, and dispute status. |

---

### C2. Minimal Phase 1 Database Design

Reuses `users`, `students`, `skills`, `evidence`, `assessments`, `assessment_attempts`, `trusted_connections`, `outbox_jobs`. Adds **6 Flyway-managed tables**:

```mermaid
erDiagram
    users ||--o| students : "1:1"
    users ||--o| verifier_profiles : "1:1 (role=VERIFIER)"
    students ||--o{ evidence : "owns"
    skills ||--o{ evidence : "tags"
    evidence ||--o{ evidence_versions : "immutable snapshots"
    evidence_versions ||--o{ verification_cases : "reviewed via"
    verifier_profiles ||--o{ verification_cases : "assigned to"
    verification_cases ||--o{ verification_decisions : "append-only decisions"
    verification_cases ||--o{ evidence_disputes : "challenged via"
    evidence ||--o{ evidence_audit_events : "append-only history"
```

**Key Constraints & Indexes**:
- `evidence_versions`: `UNIQUE(evidence_id, version_number)`, `INDEX(evidence_id, created_at)`, `sha256_hash VARCHAR(64)`, `commit_sha VARCHAR(40)`, `is_current BOOLEAN`.
- `verifier_profiles`: `UNIQUE(user_id)`, `domain_specializations JSON` (or `verifier_domain_skills`), `active BOOLEAN`, `coi_organizations JSON`.
- `verification_cases`: `INDEX(status, domain_tag)`, `INDEX(assigned_verifier_id, status)`, `FK(evidence_version_id)`, `review_tier ENUM('INITIAL','SECOND_REVIEW','ESCALATION')`.
- `verification_decisions`: `FK(case_id)`, `FK(verifier_id)`, `decision ENUM('VERIFIED','NOT_ESTABLISHED','NEEDS_MORE_EVIDENCE','ESCALATED')`, `scope TEXT NOT NULL`, `limitations TEXT NOT NULL`, `rationale TEXT NOT NULL`, `created_at TIMESTAMP NOT NULL`.
- `evidence_disputes`: `FK(case_id)`, `FK(student_id)`, `reason TEXT NOT NULL`, `status ENUM('OPEN','ASSIGNED','RESOLVED','REJECTED')`.
- `evidence_audit_events`: `subject_ref VARCHAR(64) NOT NULL` (pseudonymous), `evidence_id BIGINT`, `actor_ref VARCHAR(64)`, `actor_role VARCHAR(32)`, `event_type VARCHAR(64)`, `prev_event_hash VARCHAR(64)`, `event_hash VARCHAR(64) NOT NULL`, `payload_json JSON`.
- **Append-Only Enforcement**: Application layer exposes only `save()` (no `update`/`delete` repository methods); SHA-256 hash-chaining (`event_hash = SHA256(prev_event_hash + payload)`) detects DB-level tampering. **OPEN DECISION**: Whether production MySQL user privileges can `REVOKE UPDATE, DELETE` on `evidence_audit_events` and `verification_decisions`.

---

### C3. Per-Claim Dimension Model & Evidence Status State Machine

Instead of one overloaded status, every claim displays **4 orthogonal dimensions**:
1. **Integrity**: `HASH_RECORDED` | `INTACT` | `SUPERSEDED_BY_NEW_VERSION`
2. **Provenance**: `SELF_DECLARED` | `TEAM_CONTRIBUTION_DECLARED` | `SOURCE_CORROBORATED` | `SOURCE_UNAVAILABLE`
3. **Practical Capability**: `NOT_ASSESSED` | `DEMONSTRATED_IN_SCOPE` | `NOT_ESTABLISHED`
4. **Review Status (State Machine)**:
   - `SELF_REPORTED` → `PENDING_REVIEW` (Candidate requests review or risk-rule triggers)
   - `PENDING_REVIEW` → `VERIFIED` | `NOT_ESTABLISHED` | `NEEDS_MORE_EVIDENCE` | `ESCALATED` (Assigned `VERIFIER` only, with mandatory scope, limitations, rationale)
   - `NEEDS_MORE_EVIDENCE` → `PENDING_REVIEW` (Candidate submits new `evidence_version`)
   - `VERIFIED` | `NOT_ESTABLISHED` → `DISPUTED` (Candidate opens dispute; creates `SECOND_REVIEW` case excluding original verifier)
   - `DISPUTED` → `VERIFIED` | `NOT_ESTABLISHED` (Second `VERIFIER` resolves)
   - `VERIFIED` → `EXPIRED_OR_STALE` (Policy TTL elapsed or candidate edits evidence creating new version)
   - *Every transition writes an `evidence_audit_events` row.*

**Verification Level Wording (Per-Claim, Never Candidate-Wide)**:
- **L1 Basic**: *"Account & integrity hash recorded. Self-reported claim; practical capability not established."*
- **L2 Demonstrated**: *"Practical capability demonstrated within [Assessment/Task Scope] on [Date]. External authorship not independently reviewed."*
- **L3 Independently Reviewed**: *"Independently reviewed by qualified verifier within [Reviewed Scope] on [Date]. Limitations: [Explicit Limitations]."*

---

### C4. Backend Module Layout & Phase 1 API Specification

- **Module Layout**: Extend `com.kasumio.evidence` (add `EvidenceVersion`, `EvidenceAuditEvent`, `EvidenceTrustReportService`), add `com.kasumio.verifier` (`VerifierProfile`, `VerificationCase`, `VerificationDecision`, `EvidenceDispute`, `VerifierCaseService`, `VerifierController`). Update `ArchitectureBoundaryTest` so `verifier` cannot depend on `admin.internal` and `recruiter` cannot invoke `VerificationDecision` creation.
- **Key Phase 1 Endpoints**:
  - `POST /api/evidence` / `PUT /api/evidence/{id}` (`ROLE_STUDENT`): Creates `EvidenceVersion` + SHA-256 hash + audit event; `PUT` marks prior `VERIFIED` status as `SUPERSEDED_BY_NEW_VERSION`.
  - `GET /api/evidence/{id}/trust-report` (`ROLE_STUDENT` owner, `ROLE_VERIFIER` assigned, `ROLE_RECRUITER` with active `TrustedConnection`/application consent): Returns generated Evidence Trust Record DTO.
  - `POST /api/evidence/{id}/disputes` (`ROLE_STUDENT`): Opens `EvidenceDispute` and routes to `SECOND_REVIEW`.
  - `GET /api/verifier/cases` (`ROLE_VERIFIER`): Lists assigned cases + domain-matched queue (PII masked until claimed).
  - `POST /api/verifier/cases/{caseId}/claim` (`ROLE_VERIFIER`): Self-assigns case after COI check.
  - `POST /api/verifier/cases/{caseId}/decisions` (`ROLE_VERIFIER`): Submits `VERIFIED` / `NOT_ESTABLISHED` / `NEEDS_MORE_EVIDENCE` / `ESCALATED` with `@NotBlank` `scope`, `limitations`, `rationale`.
  - `POST /api/admin/verifiers` (`ROLE_ADMIN`): Onboards/updates `VerifierProfile` and domain specializations (audited).
- **Error Model**: Standard Spring `ProblemDetail` / JSON `{ status, error, message, timestamp }` with `403` on COI/unauthorized access and `409` on invalid state transitions.

---

### C5. UI Plan (Reusing Existing Design System)

Preserve `KasumoLayout`, Tailwind slate/emerald/amber tokens, and existing `EvidenceLadderBadge` / `ProofStrip` components:
- **Student**: Add version history, SHA-256/commit metadata, 4-dimension status pills, "Request Review" / "Dispute Decision" modal, and read-only Trust Report drawer on `EvidencePage.jsx`.
- **Recruiter**: Update `VerificationPage.jsx` / candidate modals to **read-only** Trust Report inspection (removing recruiter "Verify" buttons to enforce separation of duties).
- **Verifier (New Separate Portal `/verifier/*`)**: Dedicated `VerifierLayout` + `VerifierQueuePage`, `VerifierCaseDetailPage` (raw evidence & deterministic facts shown *above* any AI notes; rubric checklist; COI attestation; decision form; escalation/dispute tab).
- **Admin**: Add "Verifiers & Disputes" management tab in `AdminUsersPage` / `AdminCasesPage` without altering student/recruiter layouts.

---

### C6. AI vs Human Responsibility Matrix

| Task | AI Role | Human (`VERIFIER` / `ADMIN`) Role | Hard Guardrail |
|---|---|---|---|
| **Code & Test Execution** | None | Inspects deterministic pass/fail facts | Deterministic facts shown first |
| **Submission Summary / Gap Hints** | Advisory summary citing file/line | Evaluates against rubric; may override | Zero confidence %; prompt-injection sanitization |
| **Fraud / Manipulation Suspicions** | Flags anomaly for triage only | Investigates & decides (`SafetyCase` / `ESCALATED`) | AI **never** marks fraud or rejects candidate |
| **Final Verification Decision** | Prohibited | `VERIFIER` issues scoped decision + rationale | Mandatory human `verifier_id` + timestamp |
| **Disputes & Appeals** | Prohibited | Independent second `VERIFIER` resolves | Original verifier excluded by DB/service check |

---

### C7. Threat Model & Privacy Assessment (DPDP Act 2023)

- **SSRF**: Block private/loopback/link-local IPs if URL validation is added; in Phase 1, store URLs without server-side fetching.
- **IDOR**: Strict service-level ownership/relationship/case-assignment checks on `GET /api/evidence/{id}` and `/uploads/**`.
- **COI / Self-Review**: Enforced in `VerifierCaseService` (`verifier.userId != student.userId` and `verifier.orgId != opportunity.orgId`).
- **DPDP Act 2023**:
  - **Consent & Purpose**: Granular disclosure via `TrustedConnection` + explicit evidence visibility.
  - **Data Minimization**: Remove mandatory webcam/screen-recording from `ProctoredDevicePermissionCard.jsx`.
  - **Erasure vs Audit**: Pseudonymous `subject_ref` in `evidence_audit_events` allows deleting PII in `users`/`students` while keeping tamper-evident audit chains intact.
  - **Grievance/Disputes**: `evidence_disputes` provides a formal, tracked challenge mechanism.

---

### C8. Phased Plan (PR-Sized Increments)

| PR | Scope | Complexity | Dependencies | Risks / Breaking Changes |
|---|---|---|---|---|
| **PR-1** | Security & Hygiene Fixes: Lock down `/uploads/**`, fix `EvidenceService.getEvidenceById` IDOR, add `X-XSRF-TOKEN` to CORS, move `h2` to `test` scope, remove `0.95` stub confidence | **M** | None | Existing frontend `/uploads/case-attachments/` links must use authenticated endpoint |
| **PR-2** | Reconcile `schema-test.sql` with Flyway `V1`–`V22` and enable Flyway validation in CI | **M** | PR-1 | May surface latent test fixture issues |
| **PR-3** | Evidence Versioning & Append-Only Audit (`evidence_versions`, `evidence_audit_events` with SHA-256 hash-chaining, immutable verified evidence) | **M** | PR-2 | Editing verified evidence invalidates prior verification |
| **PR-4** | `VERIFIER` Role, `verifier_profiles`, `verification_cases`, `verification_decisions`, `evidence_disputes` + remove recruiter/admin verify endpoints | **L** | PR-3 | **Breaking**: `/api/evidence/{id}/verify` removed for `RECRUITER`/`ADMIN` |
| **PR-5** | Verifier Dashboard UI (`/verifier/*`), Student Dispute/Trust Report UI, Recruiter read-only Trust Report | **L** | PR-4 | None (additive UI) |
| **PR-6** | External Code Judge hardening (disable local `ProcessBuilder` fallback) & optional proctoring | **S** | PR-1 | Coding execution disabled unless `ExternalHttpCodeJudge` URL is configured |

---

### C9. Phase 1 Test & Acceptance Criteria

1. **Unauthorized Access / IDOR**: `RECRUITER` without `TrustedConnection`/case cannot `GET /api/evidence/{id}`; unauthenticated user gets `401` on `/uploads/case-attachments/*`; `RECRUITER` and `ADMIN` get `403` on `POST /api/verifier/cases/{id}/decisions`.
2. **COI & Self-Review**: `VERIFIER` attempting to claim or decide their own evidence or an applicant's evidence for their own org gets `403`.
3. **Tampered Evidence**: Editing `Evidence` creates a new `evidence_versions` row, marks prior verification `SUPERSEDED_BY_NEW_VERSION`, and appends to `evidence_audit_events`; mutating an audit row breaks `event_hash` chain verification.
4. **Unavailable External Source**: Submitting an unreachable/private repo URL records `SOURCE_UNAVAILABLE` (never `VERIFICATION_FAILED` or fraud).
5. **SSRF Attempt**: Any URL targeting `127.0.0.1`, `169.254.169.254`, or RFC1918 ranges is rejected by URL validator without outbound connection.
6. **AI False Positive / Separation**: `AiEvaluationEngine` returns no hardcoded `0.95` confidence and never alters deterministic marks or blocks human review.
7. **Dispute Routing**: Candidate dispute creates `SECOND_REVIEW` case and rejects assignment to the original `verifier_id`.

---

### C10. Consolidated List of OPEN DECISIONS

1. **Sandbox Technology**: Which external sandbox will be used in production (`ExternalHttpCodeJudge`/Judge0 self-hosted vs managed API), given Render's 512 MB RAM container cannot host Docker-in-Docker?
2. **AI Provider & Data-Sharing Policy**: Which LLM provider (if any) will replace the `AiEvaluationEngine` stub, and what candidate consent/DPA terms govern sending candidate code to a third party?
3. **GitHub Integration Type & Scopes (Phase 3)**: GitHub App (recommended, repo-selected read-only) vs OAuth App, and encryption key management for stored tokens?
4. **MySQL Append-Only Enforcement**: Can the production MySQL user be restricted (`REVOKE UPDATE, DELETE` on `evidence_audit_events` and `verification_decisions`) via separate migration vs runtime DB credentials?
5. **Human Verifier Funding & SLA Model**: Who staffs and funds `VERIFIER`s (platform-employed, vetted community, or B2B SLA), and what turnaround SLA applies to initial reviews vs disputes?
6. **Retention & Expiry Periods**: What are the exact TTLs for `EXPIRED_OR_STALE` verifications, `evidence_disputes` response SLAs, and DPDP Act 2023 inactive-account retention periods?
7. **Legacy Verification Endpoints**: Confirm whether `POST /api/evidence/{id}/verify` and `/api/recruiter/verifications/*` can be deprecated/removed immediately in PR-4 once `VERIFIER` is introduced.
