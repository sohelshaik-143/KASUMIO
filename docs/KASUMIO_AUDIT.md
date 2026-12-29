# KASUMIO 2.0 — Master Repository Audit Report

**Stage:** 1 (Read-Only Engineering & Production Readiness Assessment)  
**Date:** 2026-12-29  
**Auditor Role:** Principal Software Architect, Senior Java Backend Engineer, Application Security Engineer, Database Architect, QA Lead  
**Scope:** Full-repository static & local-test audit of `c:\Users\Lenovo\Downloads\startups\KASUMIO`

---

## 1. Executive Summary

KASUMIO 2.0 is a modular monolith (React 18 + Vite 5 frontend, Java / Spring Boot 3.3.5 backend, MySQL 8.0 production / H2 test database) positioning itself as a "Truth-First Talent Intelligence Platform for Students."

The codebase has strong architectural intent in several areas—specifically:
- **Modular Monolith Boundaries:** Enforced via ArchUnit (`ArchitectureBoundaryTest` passed 2/2).
- **Fail-Closed Code Execution:** `IsolatedCodeExecutionEngine` and `DisabledCodeJudge` prevent host-process execution when no external sandbox is configured.
- **Hardened Admin Authentication:** Owner-only admin login (`AdminAuthController`), Argon2id password hashing, HttpOnly `SameSite=Strict` admin session cookies, CSRF protection on `/api/admin/**`, and WebAuthn/TOTP/Recovery flows.
- **Trust Engine Foundation (Uncommitted):** `V23__trust_engine_phase1.sql` and `com.kasumio.verifier` introduce immutable `EvidenceVersion` snapshots, hash-chained `EvidenceAuditEvent` logs, domain-scoped `VerificationCase` queues, and `EvidenceTrustReportService`.

However, **the repository is NOT READY FOR PRODUCTION**. Critical and high-severity blockers exist across database migrations, evidence persistence, verification integrity, admin bootstrap configuration, and the automated test suite (17 of 99 backend tests currently fail, and frontend tooling could not execute in this environment due to missing `node.exe` on `PATH`).

---

## 2. Repository Baseline

| Attribute | Observed Value |
| :--- | :--- |
| **Current Branch** | `main` |
| **HEAD Commit** | `cbae5ed6de0050b0f8caf45b1707fb14b90e33c8` (`Revert "fix(frontend): auto-wake backend on app load and keep alive during active sessions"`) |
| **Remote** | `origin` → `https://github.com/sohelshaik-143/KASUMIO.git` |
| **Other Branches** | `feature/production-stabilization-and-deployment`, `feature/skill-dna-recruiter-assessments` |
| **Pre-existing Working Tree State** | **Dirty (preserved untouched):** 40+ modified tracked files (including backend auth/evidence/assessment/tests, frontend pages/components/screenshots) and 15+ untracked paths (`com.kasumio.verifier.*`, `EvidenceAuditEvent*`, `EvidenceVersion*`, `V23`–`V25` migrations, `docs/trust-engine/`, `frontend/src/pages/verifier/`, `TrustReportModal.jsx`, `verifierApi.js`). |
| **Audit-Created File** | `docs/KASUMIO_AUDIT.md` (only file created/modified by this audit). |

### Conflicting / Outdated Project Instructions Observed
- `README.md` still refers to **KASUMO**, claims **14 database tables**, **9/9 tests passing**, and **Flyway V1–V21**, whereas the actual codebase has 63 JPA repositories and Flyway migrations `V1`–`V25`.
- `docs/architecture.md` references `V1`–`V19+`, while `docs/ADMIN_API_AND_PERMISSIONS.md` references `V20`–`V21` and documents `KASUMIO_BOOTSTRAP_OWNER_EMAIL` / `KASUMIO_BOOTSTRAP_OWNER_PASSWORD`, which conflict with `StartupSecurityValidator.java`.
- `.agent/PROMPT.md` and `.agent/STEERING.md` target an autonomous Ralph loop on emulated `aarch64` Linux and are unrelated to the current repository state.

---

## 3. Actual Architecture

- **Backend:** Spring Boot 3.3.5 (`pom.xml` targets Java 17; `Dockerfile` and `.github/workflows/ci.yml` build/run with JDK 21). Single deployable JAR (`kasumio-backend-0.0.1-SNAPSHOT.jar`) organized into domain packages: `auth`, `user`, `organization`, `student`, `skill`, `evidence`, `verifier`, `opportunity`, `assessment`, `connection`, `discovery`, `action`, `admin`, `common`, `config`.
- **Frontend:** React 18.3.1, React Router 6.27.0, Axios 1.7.7, Tailwind CSS 3.4.14, Vite 5.4.9. Lazy-loaded routes in `frontend/src/App.jsx` covering Student, Recruiter, Verifier, and Admin portals.
- **Database:**
  - `prod` profile (`application-prod.yml`): MySQL 8.0, HikariCP (`maximum-pool-size: 5`), `hibernate.ddl-auto: validate`, Flyway enabled (`V1`–`V25`).
  - Default `safe` / `local` / `test` profiles (`application.yml`, `application-local.yml`, `application-test.yml`): H2 in-memory (`MODE=MySQL;DATABASE_TO_LOWER=TRUE`), `flyway.enabled: false`, `sql.init` using `schema-test.sql` + `data-test.sql` / `data-local.sql`.

---

## 4. Existing Feature Inventory & Classification

Classification criteria:
- **WORKING:** Implementation and supporting evidence/tests establish expected behavior.
- **PARTIAL:** Core code exists, but critical paths are incomplete or split across legacy/new implementations.
- **BROKEN:** Observed code or test execution demonstrates failed behavior.
- **MISSING:** No implementation found.
- **UNVERIFIABLE:** Insufficient evidence or execution blocked in this environment.

| Feature | Classification | Evidence / Notes |
| :--- | :--- | :--- |
| Modular Monolith Boundaries | **WORKING** | `ArchitectureBoundaryTest` passed (2/2). |
| User Registration & Login (Student/Recruiter) | **PARTIAL** | Works for Students; Recruiter public registration sets `PENDING` with `token=null`, breaking 15 existing integration tests that expect immediate JWT. |
| Admin Multi-Step Auth (Password + WebAuthn + Recovery + Session) | **PARTIAL** | Hardened cookie/CSRF/WebAuthn flow exists, but `recoveryVerify` + `FACE` path is broken (`faceChallenge`/`faceVerify` require `WEBAUTHN` AMR, rejecting `RECOVERY` AMR), and bootstrap env vars conflict. |
| Student Evidence Submission (Text/URL) | **PARTIAL** | Persists single-skill `Evidence` + `EvidenceVersion` + `EvidenceAuditEvent`; **BROKEN** for deletion of unreviewed evidence with versions (returns `409 Conflict` in `EvidenceOwnershipTest`). |
| Evidence Screenshot Proof | **BROKEN** | Frontend (`EvidenceFormModal.jsx`) sends `photoUrl` (base64) and stores in `localStorage`; backend `EvidenceRequest` and `Evidence` ignore it completely. |
| Multi-Language / Multi-Skill Project Support | **MISSING** | `Evidence` has `@ManyToOne Skill` (`skill_id NOT NULL`); `EvidenceRequest` accepts only a single `skillId`. |
| Independent Verifier Trust Engine (`/api/verifier/**`) | **PARTIAL** | Case claiming, COI checks, `VerificationDecision`, `EvidenceDispute`, and `EvidenceTrustReportService` exist, but `submitDecision` does not reject stale cases if evidence was edited while `OPEN`/`IN_REVIEW`, and `EvidenceService.mapToResponse` ignores `VerificationDecision`. |
| Legacy Recruiter/Admin Verification (`/api/evidence/{id}/verify`) | **PARTIAL** | Still active alongside Trust Engine; `Verification` entity is not bound to `EvidenceVersion`. |
| Code Execution Sandbox | **WORKING** | Fails closed via `DisabledCodeJudge` / `IsolatedCodeExecutionEngine` when no external judge is configured. |
| Database Migrations (`V1`–`V25`) | **BROKEN** | `V24` and `V25` use `ADD COLUMN IF NOT EXISTS`, which is invalid syntax in MySQL 8.0. |
| Frontend Build & E2E Tests | **UNVERIFIABLE** | `node.exe` is not installed/on `PATH` in this environment; Vitest, Vite build, and Playwright could not be executed. |

---

## 5. Findings Table & Detailed Findings

| ID | Finding | Status | Severity | File and line | Problem | Impact | Fix | Verification test |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **F-01** | Evidence screenshots are never persisted by backend | **CONFIRMED** | **HIGH** | `EvidenceFormModal.jsx:120-131`, `EvidenceRequest.java:10-37`, `Evidence.java:10-45` | Frontend sends `photoUrl` (base64 data URL) and caches it in `localStorage`; backend DTO/entity/service ignore `photoUrl` and have no screenshot storage. | Screenshots are invisible to verifiers/recruiters and lost across devices/browsers. | Add multipart upload or validated storage key (`LocalStorageService`) for evidence screenshots, persist `screenshot_key` in a new migration, and serve via authenticated endpoint. | Integration test uploading PNG, fetching from another user/session, verifying bytes match. |
| **F-02** | Flyway `V24` & `V25` use invalid MySQL 8.0 syntax | **CONFIRMED** | **CRITICAL** | `V24__gate3_remediation.sql:7-12`, `V25__gate4_remediation.sql:6-7` | `ALTER TABLE ... ADD COLUMN IF NOT EXISTS` is MariaDB/H2 syntax and causes a SQL syntax error on MySQL 8.0. | Production startup with Flyway enabled will fail on `V24` and `V25`. | Replace `ADD COLUMN IF NOT EXISTS` in `V24` and `V25` (or add MySQL 8.0-compatible migration if already applied anywhere, though these are currently uncommitted). | Run Flyway migration against a local MySQL 8.0 container (`docker-compose.yml`). |
| **F-03** | Admin bootstrap env-var mismatch & startup crash risk | **CONFIRMED** | **HIGH** | `StartupSecurityValidator.java:42-44,85`, `AdminRbacSeeder.java:133-135`, `ADMIN_API_AND_PERMISSIONS.md:51-53` | Docs & `AdminRbacSeeder` use `KASUMIO_BOOTSTRAP_OWNER_EMAIL/PASSWORD` (>=10 chars); `StartupSecurityValidator` requires `ADMIN_OWNER_EMAIL`, `ADMIN_BOOTSTRAP_EMAIL/PASSWORD` (>=12 chars) and aborts startup if an `ADMIN` exists without `ADMIN_OWNER_EMAIL`. | Following documented deployment instructions causes startup failure on subsequent boot or leaves admin login disabled (`ADMIN_AUTH_ENABLED=false`). | Unify bootstrap env-var names across `StartupSecurityValidator`, `AdminRbacSeeder`, `render.yaml`, and `ADMIN_API_AND_PERMISSIONS.md`. | Integration test starting context with unified env vars and verifying idempotent reboot. |
| **F-04** | Deleting unreviewed evidence fails with `409 Conflict` | **CONFIRMED** | **HIGH** | `EvidenceService.java:154-189`, `EvidenceOwnershipTest.java:115-117` | `deleteEvidence` deletes `Verification` and `VerificationRequest` rows, but not `EvidenceVersion` rows, triggering `DataIntegrityViolationException` (`409`). | Students cannot delete their own unreviewed evidence; `EvidenceOwnershipTest` fails. | Delete `evidenceVersionRepository.findByEvidenceIdOrderByVersionNumberDesc(id)` before `evidenceRepository.delete(evidence)` (or archive consistently). | `EvidenceOwnershipTest.testEvidenceCreationAndStudentIsolation` passes (`204 No Content`). |
| **F-05** | Split-brain verification & stale case decision risk | **CONFIRMED** | **HIGH** | `Verification.java:16-18`, `VerificationService.java:98`, `VerifierCaseService.java:168-202`, `EvidenceTrustReportService.java:139-144` | Legacy `Verification` is not bound to `EvidenceVersion`; `VerifierCaseService.submitDecision` does not reject cases whose `evidenceVersion` is no longer `current`; `isDecisionForCurrentVersion` returns `true` if `decision.getEvidenceVersion()` is `null`. | Legacy verifications are unversioned; `EvidenceService.mapToResponse` ignores `VerificationDecision`; stale cases can be decided. | Deprecate/migrate legacy `Verification` to require `evidenceVersion`, reject `submitDecision` when `!vc.getEvidenceVersion().isCurrent()`, and return `false` when `decision.getEvidenceVersion() == null`. | `TrustEngineIntegrationTest` verifying edit-while-in-review blocks decision on stale version. |
| **F-06** | Single-skill-per-evidence limitation | **CONFIRMED** | **MEDIUM** | `Evidence.java:20-22`, `EvidenceRequest.java:12-13`, `EvidenceFormModal.jsx:183-200` | `Evidence` has `@ManyToOne Skill` (`skill_id NOT NULL`). | Multi-language / full-stack projects cannot represent multiple languages, frameworks, DBs, or cloud tools. | Add normalized `evidence_skills` many-to-many join table (keeping provenance distinction between student-declared vs verified). | Integration test creating evidence with 3+ skills and verifying Skill DNA & matching. |
| **F-07** | Admin `RECOVERY` + `FACE` auth flow deadlock | **CONFIRMED** | **MEDIUM** | `AdminAuthController.java:171-175,183,192` | `recoveryVerify` issues `preAuthToken` with `amr=["PASSWORD","RECOVERY"]` and `nextStep="FACE"`, but `faceChallenge` and `faceVerify` require `List.of("PASSWORD", "WEBAUTHN")`. | If `faceVerificationEnabled=true`, an admin using a recovery code is blocked at the face step with `401`. | Allow `WEBAUTHN` or `RECOVERY` in `faceChallenge` / `faceVerify` AMR check. | MockMvc test for `recoveryVerify` -> `faceChallenge` -> `faceVerify` when face verification is enabled. |
| **F-08** | 15 Recruiter integration tests fail due to `PENDING` registration | **CONFIRMED** | **MEDIUM** | `AuthService.java:72-74,110-112`, `RecruiterAgentIntegrationTest.java:90` | Public recruiter registration now sets `PENDING` and returns `token=null`, while existing integration tests expect an active token from `/api/auth/register`. | 15 integration tests fail with `401 Unauthorized` (`Bearer null`). | Update test helpers to approve/activate test recruiters (or seed active test recruiters) without weakening production `PENDING` enforcement. | `./mvnw.cmd test` passes all 99 tests. |
| **F-09** | Non-admin JWT stored in `localStorage` | **CONFIRMED** | **MEDIUM** | `AuthContext.jsx:75`, `client.js:102` | Student/Recruiter/Verifier JWTs are stored in `localStorage` (`kasumio_token`). | Any XSS vulnerability exposes long-lived (24h) bearer tokens. | Migrate non-admin auth to `HttpOnly; Secure; SameSite=Strict` cookies or short-lived access tokens + refresh rotation. | Security test verifying no JWT in `localStorage` and cookie-based auth works. |
| **F-10** | H2 database packaged in production artifact | **CONFIRMED** | **LOW** | `backend/pom.xml:106-109` | `com.h2database:h2` lacks `<scope>test</scope>`. | Unnecessary dependency in production JAR. | Add `<scope>test</scope>` (if `local` profile is not used from prod JAR) or keep dev-only. | `mvn dependency:tree -Dscope=runtime` excludes `h2`. |

---

## 6. Security & Credential Exposure Assessment

- **Secrets Scan:** No active production API keys, database passwords, or private keys were found in tracked configuration files (`application.yml`, `application-prod.yml`, `render.yaml`, `docker-compose.yml`, `frontend/.env.production`).
- **Historical Secret:** `JwtTokenProvider.java:19` explicitly defines `OLD_COMMITTED_SECRET` to reject a previously committed default JWT secret at startup. Production deployments must rotate `JWT_SECRET` (Render uses `generateValue: true` in `render.yaml`).
- **Demo Credentials:** `LocalDemoDataSeeder.java` (`@Profile({"local", "dev"})`) seeds `recruiter@kasumio.com`, `student@kasumio.com`, and `verifier@kasumio.com` with `password123`. `StartupSecurityValidator` blocks `local`/`dev` profiles and H2 in `prod`.
- **Password Hashing:** `SecurityConfig.passwordEncoder()` uses Argon2id for encoding and supports legacy BCrypt verification.
- **Rate Limiting & Firewall:** `RateLimitFilter` enforces sliding-window limits; `AdminFirewallFilter` supports IP/CIDR allowlisting (`KASUMIO_ADMIN_ALLOWED_IPS`). Note: `RateLimitFilter`, `JwtAuthenticationFilter`, and `AdminFirewallFilter` are `@Component`s *and* added in `SecurityConfig` without `FilterRegistrationBean.setEnabled(false)`, which relies on `OncePerRequestFilter` to prevent double execution.

---

## 7. Authentication, Authorization & Lifecycle Pseudocode

### Authentication (Non-Admin vs Admin)
```text
POST /api/auth/login (Student / Recruiter / Verifier):
  user = findByEmail(email)
  verify Argon2id/BCrypt password; reject 401 on mismatch
  if user.status != ACTIVE -> 403
  if user.role == ADMIN -> 403 (must use /api/admin/auth/*)
  return JWT(sub=email, role, tv=tokenVersion, type="USER") -> stored in localStorage

POST /api/admin/auth/login (Owner Admin only):
  require adminAuthEnabled == true and email == ADMIN_OWNER_EMAIL
  verify password -> issue short-lived preAuthToken(amr=["PASSWORD"])
  -> WebAuthn assertion (or Recovery code) -> amr=["PASSWORD","WEBAUTHN"|"RECOVERY"]
  -> [optional Face verify] -> issue AdminSession(jti) in HttpOnly SameSite=Strict cookie
```

### Project Submission & Evidence Persistence
```text
POST /api/evidence (Student):
  validate EvidenceRequest (single skillId, title, description, evidenceUrl, evidenceType)
  // NOTE: photoUrl from EvidenceFormModal is ignored by backend and only saved to browser localStorage
  save Evidence(student, single skill, ...)
  create EvidenceVersion(v1, sha256Hash, sourceType, commitSha, contributionDeclaration, current=true)
  append EvidenceAuditEvent(EVIDENCE_CREATED, hash-chained)
```

### Evidence Verification (Dual Paths)
```text
Path A (Trust Engine - /api/verifier/cases):
  Student requests review -> VerificationCase(OPEN, bound to current EvidenceVersion)
  VERIFIER claims case (domain match + no COI) -> IN_REVIEW
  VERIFIER submits decision -> VerificationDecision(bound to vc.evidenceVersion) + AuditEvent
  // GAP: submitDecision does not check if vc.evidenceVersion.isCurrent() is still true

Path B (Legacy - /api/evidence/{id}/verify):
  RECRUITER/ADMIN verifies -> Verification(evidence_id UNIQUE) // NOT bound to EvidenceVersion
```

### Recruiter Access
```text
GET /api/evidence/{id} or GET /api/evidence/{id}/trust-report:
  if RECRUITER: require status == ACTIVE, org.isApproved(), and VerificationRequest exists for (evidenceId, orgId)
```

---

## 8. Database, Migration & Deployment Assessment

- **MySQL 8.0 Compatibility Blocker:** `V24__gate3_remediation.sql` and `V25__gate4_remediation.sql` use `ADD COLUMN IF NOT EXISTS`, which is invalid in MySQL 8.0.
- **Schema Parity:** `V23`–`V25` exist in `db/migration/`, and `schema-test.sql` was also modified in the working tree for H2 test parity.
- **Deployment Configs:**
  - `Dockerfile` / `backend/Dockerfile`: Multi-stage Temurin 21 build, non-root `spring` user, `-XX:MaxRAMPercentage=70.0` for 512 MB RAM.
  - `render.yaml`: Configures `SPRING_PROFILES_ACTIVE=prod`, `ADMIN_AUTH_ENABLED=true`, `CODE_EXECUTION_ENABLED=false`, `FRONTEND_URL=https://kasumio.vercel.app`. Missing `ADMIN_BOOTSTRAP_EMAIL` / `ADMIN_BOOTSTRAP_PASSWORD` documentation alignment.
  - `frontend/.env.production`: Points `VITE_API_BASE_URL` to `https://kasumio.onrender.com/api`.

---

## 9. Backend & Frontend Test Results

| Suite | Command | Working Dir | Profile / Env | Exit Code | Results |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Backend (`mvnw`)** | `.\mvnw.cmd test` (with `JAVA_HOME=C:\Program Files\Java\jdk-25.0.5.1`) | `backend/` | `test` (H2 in-memory, `flyway.enabled=false`) | `1` (Failed) | **99 run, 17 failed, 0 errors, 0 skipped.** (`ArchitectureBoundaryTest`: 2/2 passed; 15 recruiter tests failed with `401`; `EvidenceOwnershipTest`: 1 failed with `409`; `FairTechnicalVerificationTest`: 1 failed expecting `O(N)` got `N/A`.) |
| **Frontend Vitest** | `npm test` | `frontend/` | Windows PowerShell | Not run | Blocked: `node.exe` not found on `PATH`. |
| **Frontend Build** | `npm run build` | `frontend/` | Windows PowerShell | Not run | Blocked: `node.exe` not found on `PATH`. |
| **Frontend E2E** | `npm run test:e2e` | `frontend/` | — | Not run | Blocked: `node.exe` not found on `PATH` and no live server started. |

---

## 10. Performance, Reliability & Unverified Areas

- **Performance / Reliability:** `StartupSecurityValidator` calls `userRepository.findAll()` twice on startup (should use `findByRole(Role.ADMIN)`). `RateLimitFilter` uses an in-memory `ConcurrentHashMap` (acceptable for single-instance 512 MB deployment, but not shared across replicas). `LocalStorageService` and `FileUploadController` write to ephemeral container disk (`/app/uploads/...`), which will be lost on Render container restarts/redeploys.
- **Unverified Areas:** Frontend Vitest, Vite production build, Playwright E2E suite, MySQL 8.0 Flyway execution against a live MySQL instance, and live Render/Vercel deployment behavior could not be verified in this read-only Windows environment.

---

## 11. Prioritized Remediation Roadmap & Top Five Fixes

1. **Fix `V24` and `V25` MySQL 8.0 migration syntax** (`ADD COLUMN IF NOT EXISTS` → standard MySQL `ADD COLUMN`) and verify Flyway against `mysql:8.0`.
2. **Implement backend evidence screenshot persistence** (`EvidenceRequest`, `Evidence`/`EvidenceVersion`, `LocalStorageService`/object storage, authenticated retrieval) so screenshots work across devices and for verifiers/recruiters.
3. **Fix `EvidenceService.deleteEvidence()`** to clean up `EvidenceVersion` rows on unreviewed deletion (`409` → `204`) and **unify/harden verification version binding** (reject stale `VerificationCase` decisions, deprecate unversioned legacy `Verification`, fix `isDecisionForCurrentVersion` null-guard).
4. **Unify admin bootstrap environment variables** (`ADMIN_OWNER_EMAIL`, `ADMIN_BOOTSTRAP_*` vs `KASUMIO_BOOTSTRAP_OWNER_*`) and fix the `RECOVERY` + `FACE` AMR check in `AdminAuthController`.
5. **Resolve the 17 failing backend integration tests** (recruiter `PENDING` test setup, `EvidenceOwnershipTest`, `FairTechnicalVerificationTest`) and run `npm test` + `npm run build` in an environment with Node.js installed.

---

## 12. Overall Production-Readiness Verdict

**VERDICT: NOT READY FOR PRODUCTION**

**Justification:** Flyway migrations `V24` and `V25` contain invalid MySQL 8.0 SQL syntax that will block production startup; evidence screenshots are not persisted on the backend; 17 of 99 backend tests fail; admin bootstrap variables conflict with documentation; and frontend tests/builds could not be verified.
