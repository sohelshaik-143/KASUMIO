# KASUMIO Admin Portal — API Reference, Permission Matrix & Operations

## 1. Admin Role & Permission Matrix

| Permission | `PLATFORM_OWNER` | `OPERATIONS_ADMIN` | `TRUST_SAFETY_ADMIN` | `SUPPORT_ADMIN` | `AUDITOR` |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `users.read` | Yes | Yes | Yes | Yes (masked) | Yes |
| `users.suspend` | Yes | — | Yes | — | — |
| `users.notes` | Yes | Yes | Yes | Yes | — |
| `recruiters.verify` | Yes | Yes | — | — | — |
| `opportunities.moderate` | Yes | Yes | Yes | — | — |
| `cases.manage` | Yes | — | Yes | — | — |
| `assessments.monitor` | Yes | Yes | Yes | Yes | Yes |
| `assessments.correct` | Yes | — | Yes (re-auth) | — | — |
| `audit.read` | Yes | Yes | Yes | — | Yes |
| `audit.export` | Yes | — | — | — | Yes |
| `roles.manage` | Yes (re-auth) | — | — | — | — |
| `health.read` | Yes | Yes | Yes | Yes | Yes |
| `flags.manage` | Yes (re-auth) | — | — | — | — |
| `settings.manage` | Yes (re-auth) | — | — | — | — |

---

## 2. `/api/admin/**` Endpoints

All endpoints require `ROLE_ADMIN` plus the specific permission checked via `@PreAuthorize("@adminAuth.hasPermission('...')")`.

- **Session & MFA:** `GET /api/admin/session`, `POST /api/admin/mfa/setup`, `POST /api/admin/mfa/confirm`, `POST /api/admin/mfa/reauth`
- **Overview & Health:** `GET /api/admin/overview`, `GET /api/admin/health`
- **Users:** `GET /api/admin/users`, `GET /api/admin/users/{id}`, `POST /api/admin/users/{id}/suspend`, `POST /api/admin/users/{id}/reactivate`, `POST /api/admin/users/{id}/notes`, `POST /api/admin/users/{id}/admin-role`
- **Organizations:** `GET /api/admin/organizations`, `GET /api/admin/organizations/{id}`, `POST /api/admin/organizations/{id}/transition`
- **Opportunities:** `GET /api/admin/opportunities`, `GET /api/admin/opportunities/{id}`, `POST /api/admin/opportunities/{id}/moderate`
- **Trust & Safety Cases:** `GET /api/admin/cases`, `POST /api/admin/cases`, `GET /api/admin/cases/{id}`, `POST /api/admin/cases/{id}/transition`, `POST /api/admin/cases/{id}/notes`, `POST /api/admin/cases/{id}/attachments`, `GET /api/admin/cases/{id}/attachments/{attId}`
- **Assessment Operations:** `GET /api/admin/assessments/attempts`, `GET /api/admin/assessments/attempts/{id}`, `POST /api/admin/assessments/attempts/{id}/correct-score`
- **Audit Log:** `GET /api/admin/audit`, `GET /api/admin/audit/{id}`, `GET /api/admin/audit/export`
- **Settings & RBAC:** `GET /api/admin/settings/roles`, `PUT /api/admin/settings/roles/{roleName}/permissions`, `GET /api/admin/settings/flags`, `PUT /api/admin/settings/flags/{key}`, `GET /api/admin/settings/config`, `PUT /api/admin/settings/config/{key}`

---

## 3. Migrations & Rollback Notes (V20–V21)

- **V20 (`V20__security_hardening.sql`):** Adds `users.token_version` (`INT NOT NULL DEFAULT 0`).
  - *Rollback:* `ALTER TABLE users DROP COLUMN token_version;` (only if rolling back application code that reads `tokenVersion`).
- **V21 (`V21__admin_foundation_and_features.sql`):** Adds optimistic-locking `version` columns, `organizations.verification_status`, `opportunities.moderation_status`, and all admin RBAC, MFA, audit, outbox, case, and settings tables. Existing `APPROVED` orgs are migrated to `VERIFIED`, and existing `PUBLISHED` opportunities are migrated to `moderation_status = 'APPROVED'` with `migrated_approved = TRUE`.
  - *Rollback:* Back up DB before applying; V21 is forward-only and additive (no existing data is deleted).

---

## 4. Production Deployment Checklist

1. Set `SPRING_PROFILES_ACTIVE=prod` and provide a strong 256-bit+ `JWT_SECRET`.
2. Set `FRONTEND_URL` to the exact production origin(s) (startup fails in `prod` if absent).
3. Set `ADMIN_OWNER_EMAIL`, `ADMIN_BOOTSTRAP_EMAIL`, and `ADMIN_BOOTSTRAP_PASSWORD` (>= 12 chars) for first-time `PLATFORM_OWNER` provisioning, then remove `ADMIN_BOOTSTRAP_EMAIL` and `ADMIN_BOOTSTRAP_PASSWORD` after first login and WebAuthn/MFA enrollment (keep `ADMIN_OWNER_EMAIL` set on every boot).
4. Keep `CODE_EXECUTION_ENABLED=false` unless an isolated external `code-judge` container is configured.
5. Configure Cloudflare in front with bot protection and Turnstile on `/register` and login failures.
6. Verify `spring.jpa.hibernate.ddl-auto=validate` and Flyway `V1`–`V26` applied cleanly.
