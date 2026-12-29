# KASUMIO 2.0 — Remaining Work Tracker

## Environment Blockers (Cannot Execute in Current Host Shell)
- [ ] **Node.js / npm (`node.exe` not installed on PATH):** Run `cd frontend && npm ci && npm run build && npm test && npm run test:e2e` in an environment with Node.js 18+ installed.
- [ ] **Live MySQL 8.0 Flyway Verification:** Run `docker-compose up -d mysql` and boot Spring Boot with `SPRING_PROFILES_ACTIVE=prod` (or run Flyway CLI against `mysql:8.0`) to confirm `V1`–`V26` end-to-end on real MySQL 8.0.

## Post-Release / Non-Blocking Hardening Backlog
- [ ] **Non-Admin JWT Cookie Migration (F-09):** Migrate student/recruiter/verifier JWTs from `localStorage` (`kasumio_token`) to `HttpOnly; Secure; SameSite=Strict` cookies with CSRF protection.
- [ ] **Persistent Object Storage:** Replace ephemeral local disk storage (`uploads/avatars/`, `uploads/evidence-screenshots/`) with S3/R2-compatible object storage before multi-instance or ephemeral-container production scaling.
- [ ] **External Code Judge Deployment:** Deploy isolated `code-judge` container and set `CODE_EXECUTION_ENABLED=true` if live untrusted code execution is desired in production.
