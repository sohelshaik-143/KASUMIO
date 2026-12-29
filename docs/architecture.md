# KASUMIO — Architecture Decision & Module Boundaries

**Decision:** **Modular Monolith with Enforced Module Boundaries** (not microservices), with **optional isolated extraction** strictly for untrusted code execution (`code-judge`) and, if volume warrants, an async `notification-worker`.

---

## 1. Context & Constraints

- **Codebase & Schema:** Single Spring Boot 3.3.x application backed by a single MySQL 8.0 schema (Flyway `V1`–`V26`) with cross-entity foreign keys (`users`, `organizations`, `students`, `opportunities`, `evidence`, `evidence_skills`, `evidence_versions`, `verifications`, `verification_cases`, `verification_decisions`, `assessment_attempts`).
- **Runtime Budget:** Free-tier 512 MB RAM container target (`Dockerfile` JVM flags) and HikariCP connection pool of `5`. Running 11 separate JVMs would exceed memory and connection budgets immediately, and splitting the relational schema would introduce high-risk distributed data migrations and eventual-consistency bugs.

---

## 2. Module Boundaries & Data Ownership

All new administrative capabilities live in `com.kasumio.admin` with strict package boundaries enforced by **ArchUnit** (`ArchitectureBoundaryTest`):

| Module (`com.kasumio.*`) | Owned Tables | Public Boundary |
| :--- | :--- | :--- |
| `auth` | *(uses `users`)* | `AuthService`, `JwtTokenProvider`, `SecurityConfig`, `MfaService` |
| `user` | `users` | `UserService` / `UserAdminPort` |
| `organization` | `organizations` | `OrganizationService` / `OrganizationAdminPort` |
| `student` | `students` | `StudentService` |
| `evidence` | `evidence`, `evidence_templates`, `verifications`, `verification_requests` | `EvidenceService`, `VerificationService` |
| `opportunity` | `opportunities`, `opportunity_skills`, `opportunity_interests`, `candidate_aliases` | `OpportunityService` / `OpportunityAdminPort` |
| `assessment` | `technical_screenings`, `assessment_questions`, `question_options`, `assessment_attempts`, `question_submissions`, `assessment_integrity_events` | `AssessmentService`, `AssessmentOpsPort`, `CodeJudge` |
| `connection` | `trusted_connections` | `TrustedConnectionService` |
| `discovery` | `skill_aliases`, `skill_relationships`, `technology_candidates`, `recommendation_feedback` | `OpportunityDiscoveryService` |
| `action` | `career_action_history`, `career_action_feedback`, `outcome_intelligence_events` | `CareerActionService`, `OutcomeIntelligenceService` |
| `admin` | `admin_roles`, `admin_permissions`, `admin_role_permissions`, `admin_user_roles`, `admin_mfa_credentials`, `admin_audit_logs`, `admin_user_notes`, `organization_verification_history`, `opportunity_moderation_history`, `safety_cases`, `safety_case_notes`, `safety_case_attachments`, `assessment_score_corrections`, `feature_flags`, `platform_settings`, `outbox_jobs` | `AdminAuditService`, `OutboxService`, `FeatureFlagService` |

### Boundary Rules (Enforced by ArchUnit)
1. **No Cross-Module Repository Access from `admin`:** Classes in `com.kasumio.admin..` **must not** inject or call `*Repository` interfaces from other domain packages (`user`, `organization`, `opportunity`, `assessment`, `evidence`, `student`, `connection`, `discovery`, `action`, `agent`, `goal`, `skill`). Cross-module reads/writes go through explicit service/port interfaces or dedicated read-model query services inside the owning module.
2. **No Domain Coupling to Admin Internals:** Non-admin domain modules **must not** depend on `com.kasumio.admin.web..` or `com.kasumio.admin.internal..`. They may only call `AdminAuditService` / `OutboxService` / `FeatureFlagService` public interfaces if needed.
3. **Append-Only Audit:** `AdminAuditLogRepository` exposes no update or delete methods; `AdminAuditService` writes audit records inside the **same database transaction** as every state-changing admin action.

---

## 3. Reliable Async Work (`outbox_jobs`)

Rather than introducing Kafka or RabbitMQ (unnecessary for single-instance 512 MB deployment), reliable asynchronous work (e.g. non-blocking notifications, webhook/email dispatch, background exports) uses a **database-backed outbox & job table** (`outbox_jobs`):

- **Transactional Enqueue:** Primary business actions (e.g. user suspension, org verification, case resolution) write an `outbox_jobs` row in the same ACID transaction. Primary actions **never fail** if downstream notification delivery is unavailable.
- **Idempotent Worker:** A scheduled poller claims `PENDING`/`RETRYING` jobs using `idempotency_key`, executes them, and records `COMPLETED` or schedules `RETRYING` with **exponential backoff + jitter** (`next_attempt_at`).
- **Dead-Letter & Visibility:** After `max_attempts`, jobs transition to `DEAD_LETTER` with `last_error`. Queue depth (`PENDING`, `RETRYING`, `DEAD_LETTER`) and failed jobs are surfaced in Admin Overview and Platform Health.

---

## 4. Domain Event List

| Event Type | Trigger | Outbox / Audit Consumer |
| :--- | :--- | :--- |
| `ADMIN_USER_SUSPENDED` / `REACTIVATED` | Admin suspends/reactivates user | `admin_audit_logs` + `outbox_jobs` (user notification) |
| `ADMIN_ROLE_CHANGED` | `PLATFORM_OWNER` updates admin roles | `admin_audit_logs` |
| `ORG_VERIFICATION_TRANSITIONED` | Admin moves org `SUBMITTED -> UNDER_REVIEW -> VERIFIED/REJECTED/MORE_INFO_REQUIRED` | `admin_audit_logs` + `organization_verification_history` + `outbox_jobs` |
| `OPPORTUNITY_MODERATED` | Admin approves/rejects/requests changes/archives opportunity | `admin_audit_logs` + `opportunity_moderation_history` + `outbox_jobs` |
| `SAFETY_CASE_UPDATED` | Trust & Safety triages/assigns/escalates/resolves case | `admin_audit_logs` + `safety_case_notes` + `outbox_jobs` |
| `ASSESSMENT_SCORE_CORRECTED` | Authorized admin corrects attempt score with reason | `admin_audit_logs` + `assessment_score_corrections` |
| `PLATFORM_SETTING_CHANGED` / `FEATURE_FLAG_UPDATED` | Admin updates config/flag (with reason + re-auth) | `admin_audit_logs` |

---

## 5. Service Extraction Criteria & Migration Path

A capability is extracted into a standalone service **only** when process/security/resource isolation is a hard requirement:

1. **Code Judge (`code-judge`):** Untrusted candidate code execution **must not** run on the application host in production.
   - **Contract:** `CodeJudge` interface (`JudgeSubmissionRequest -> JudgeVerdict`), implemented by `DisabledCodeJudge` (prod default when unconfigured) and `ExternalHttpCodeJudge` (HTTP client with timeouts, circuit-breaker/fallback to `UNAVAILABLE`).
   - **Extracted Service Requirements:** Separate container/runtime, no network egress, strict CPU/memory/time cgroups, own health endpoint (`/health`), own logs, own `Dockerfile`, zero shared DB access.
2. **Notification Worker (Optional):** Extract only if notification throughput or third-party provider latency degrades API threads.
   - **Migration Path:** Replace the in-process `OutboxJobPoller` with an external worker polling/consuming `outbox_jobs` via a dedicated internal API or message broker, keeping the `OutboxService` producer contract unchanged.
