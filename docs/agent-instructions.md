# MiniBank AI Coding Agent Instructions

## Purpose and authority

MiniBank is a synthetic Internet Banking MVP for local demonstration. Implement working, reviewable source code and carry authorized work through verification and delivery. Never describe it as production-ready or use real funds, usable payment credentials, or real customer data.

Apply system/developer instructions, the user's current requirements, applicable repository instructions, and this guide in that order. Inspect existing code and configuration before making architectural assumptions. This guide describes the current shared-database deployment; earlier documentation referring to one database container per service is historical. Root `AGENTS.md` is retained under the user's instruction not to overwrite it.

## Repository and architecture

- `apps/api-gateway`: independently deployable Spring Cloud Gateway application. Browser API traffic enters here; the gateway uses WebFlux.
- `services/{customer,account,card,transfer,loan,deposit}-service`: independent Spring Boot applications with their own domain models, persistence and business rules. Domain services use Spring MVC; persistence follows the existing JPA or JDBC implementation.
- `libs/security-core`: JWT validation, Keycloak authority conversion and shared access policy.
- `libs/service-foundation`: reusable HTTP errors, validation, correlation, identity resolution and scoped OAuth clients. Shared libraries must not contain domain entities or repositories.
- `frontend/internet-banking`: React customer workspace and protected operator/admin portal.
- `infra/docker`, `docker-compose.yml`: images, schema bootstrap, Keycloak realm and local orchestration.
- `scripts`: development provisioning, synthetic seeding, smoke checks and explicit reset/migration operations.
- `docs`: architecture, service contracts, demo instructions and actual verification evidence.

Deploy one PostgreSQL 17+ instance with one database, `minibank`. Schemas are `customer`, `account`, `card`, `transfer`, `loan`, `deposit`, and `keycloak`. Each has a distinct restricted login and credentials. Select the owning schema with JDBC `currentSchema` and the role search path; keep Liquibase history in that schema. Only `postgres-init` uses bootstrap administrator credentials. Do not grant services cross-schema access, introduce cross-service foreign keys, share JPA entities, or query another service's tables. Sharing a database does not permit shared domain ownership or distributed database transactions.

Use explicit service HTTP contracts and scoped client credentials for internal communication. Keep static Gateway routes under `/api/v1`. Do not introduce Eureka, Config Server, Kubernetes or additional infrastructure without an explicit requirement.

## Required libraries and implementation conventions

Use Java 21, Spring Boot 4.x, a compatible Spring Cloud Gateway release, Gradle Kotlin DSL, PostgreSQL, Liquibase, Spring Security OAuth2 Resource Server, Keycloak, RabbitMQ, Actuator and Micrometer. Reuse repository-pinned versions and the Gradle BOMs; verify compatibility before changing versions. Never add Flyway or a parallel migration framework. Add immutable Liquibase changesets rather than editing deployed changesets.

Frontend requirements are React, TypeScript, Vite, Ant Design and icons, React Router, TanStack Query, React Hook Form, Zod, `keycloak-js`, and `decimal.js` for financial estimates. Use typed API clients and environment-configured endpoints. Keep strict TypeScript and the existing ESLint configuration. Commit `package-lock.json`; use `npm ci` for reproducible installation. Add dependencies only for a concrete requirement and inspect dependency scan findings.

Follow the surrounding code style without unrelated reformatting. Prefer descriptive names and cohesive domain services. Use immutable Java record DTOs, explicit mapping and request validation. Use UUID identifiers, BigDecimal for backend money, AZN precision of two fractional digits, and explicit rounding. Never use float/double for monetary calculations. UI estimates are informational; backend calculations and snapshots are authoritative.

## Authentication and authorization

- Keycloak realm: `minibank`. The SPA uses Authorization Code with PKCE S256. Keep bearer and refresh tokens in memory only; never store them in localStorage, sessionStorage, URLs or persisted query caches.
- Gateway and every microservice validate JWT issuer, audience, signature and expiration. Retain deny-by-default route policy and service-level authorization.
- Human roles are CUSTOMER, BANK_OPERATOR and ADMIN; SERVICE is reserved for internal service accounts. Require the appropriate client permission and OAuth scope as well as the role. ADMIN has only explicitly granted capabilities, not an implicit authorization bypass.
- Derive customer identity from the validated Keycloak subject and trusted canonical identity mapping. Client-supplied customerId, accountId or headers confer no ownership. Check ownership at every applicable read and mutation.
- BANK_OPERATOR customer access is restricted by validated `assigned_customer_ids`. Missing, malformed or excessive assignments fail closed. Bound search terms and page sizes; do not add unrestricted sensitive-data exports.
- Use allowlisted clients, target audiences and narrow scopes for client-credentials calls. Never forward a service token as customer ownership proof.
- Keycloak administration stays server-side. Limit exposed operations to application roles and operator assignments, reject self changes and SERVICE manipulation, and audit changes. Never expose `KEYCLOAK_ADMIN_SERVICE_SECRET` to Vite or a browser.
- Configure credentials through environment variables/private `.env`. Never print, commit or place credentials, signing keys, JWTs or refresh tokens in fixtures, logs, events or documentation. Use synthetic data and ephemeral test-only signing keys.
- Login redirect, logout redirect and web origins must be explicitly allowlisted. Local supported origins are localhost and 127.0.0.1 on ports 3000 and 5173. Update an existing realm through the provisioning script; restarting Keycloak does not reimport it.

## Banking capabilities and invariants

**Customer:** Own canonical profile, unique subject/customer number/email, ACTIVE or BLOCKED status, optimistic version and timestamps. Self-service always uses authenticated identity. Enforce blocked-customer rules consistently, including internal eligibility.

**Accounts and ledger:** Account-service alone changes current-account balances. Every financial posting uses one local PostgreSQL transaction with concurrency control, stable operation IDs, unique idempotency keys and immutable debit/credit ledger records. Prevent overdrafts, lost updates, invalid precision, inactive accounts and currency mismatches. Never add an arbitrary public balance-update endpoint. Ledger entries are the authoritative money movement record.

**Transfers:** Verify source ownership, allow an active eligible destination belonging to another customer, reject identical accounts, and atomically debit/credit through account-service. Persist PENDING/COMPLETED/FAILED state. After a timeout, query or retry the same stable operation ID; an uncertain outcome must stay pending for reconciliation. RabbitMQ never performs atomic funds movement.

**Cards:** Validate active products, customer identity and active owned AZN accounts. Protect order retries with idempotency. Support REQUESTED/APPROVED/REJECTED/ISSUED orders and INACTIVE/ACTIVE/BLOCKED cards. Approval issues only synthetic masked identifiers. Never generate or store usable PANs, CVVs or PINs.

**Loans:** Validate active customer/product, amount, term and receiving-account ownership. Calculate annuity estimates with BigDecimal rounding and preserve the contractual rate snapshot. Only explicitly authorized staff can decide applications. Disburse through idempotent account-service postings and reconcile uncertain outcomes. Preserve immutable decision history. Approval is simulated; full repayment and real credit scoring are outside MVP.

**Deposits:** Validate product terms, amount, active owned source account and funds. Preserve contractual rate and maturity snapshots. Funding must debit the current account and credit an explicit account-service demo deposit liability record. Activate only after confirmed funding; reconcile timeouts. Maturity estimates use simple interest. No early withdrawal, real interest accrual or automatic rollover.

**Staff/admin UI:** Operators search within assignments, read customer account summaries and transfer/deposit statuses, and review loan/card requests. Require confirmation for approvals and a validated reason for rejections. Admin product management supports create/update/deactivate without changing existing contractual snapshots. Navigation is role-aware; backend authorization remains authoritative.

## Events, audit and observability

Use the durable topic exchange `minibank.domain.events`. Versioned JSON envelopes contain eventId, eventType, schemaVersion, aggregateId, occurredAt, correlationId and a deliberately selected payload. Event types include CardOrdered, CardIssued, TransferCompleted, LoanApproved, LoanDisbursed and DepositOpened. Exclude credentials, JWTs, contact information and full account details.

Enqueue events in the same local transaction as the business state change. Publish durable outbox rows with confirms and retry/backoff; delivery is at least once, never exactly once. Consumer inboxes deduplicate event IDs across restarts. Use durable queues, finite consumer retries and dead letters. Preserve original IDs when replaying. Consumers must never repeat financial postings. Notification logs are sanitized projections, not proof of exactly-once delivery.

Audit money movement, orders, decisions, product/user changes and security-relevant operations with actor subject, action, target, timestamp, outcome and correlation ID. Propagate validated correlation IDs through Gateway, HTTP clients and RabbitMQ headers. Use structured JSON logs, low-cardinality metrics and health checks; never use customer IDs or tokens as metric labels. Keep `/actuator/health` available and restrict sensitive actuator endpoints.

EPIC-11 audit/metrics completeness and broker outage/restart behavior are not fully verified. Consult `docs/domain-events.md` and `docs/verification.md`; do not turn an implementation intention into a reliability claim.

## Frontend behavior

Build functional, responsive pages using navy, white and restrained blue Ant Design tokens. Maintain desktop/mobile navigation, accessible labels and controls, loading/error/empty states, AZN formatting and standard 401/403/404/session-expired pages. Use implemented Gateway APIs instead of mock records.

Disable duplicate submissions and retain stable idempotency keys for identical payload retries. Never automatically retry a financial mutation with a fresh key. Show pending/unknown outcomes honestly and refresh/reconcile them. Display API validation and correlation details without leaking sensitive information. Clear user-specific cached data on identity changes and logout.

## Agent responsibilities

1. Read the relevant source, service contracts, migrations and documentation; inspect current changes before editing. Preserve the user's work and existing data.
2. Identify authorization boundaries, transactional invariants and migration effects before implementing a change. Ask only for information or approval genuinely needed to proceed.
3. Implement complete vertical flows: backend policy/business logic/persistence, typed API, functional UI, migrations, tests and documentation as applicable. Do not substitute static wireframes or placeholder controllers for implemented APIs.
4. Keep changes focused, reversible where practical and consistent with existing libraries. Do not hide failures by weakening authorization, disabling assertions or suppressing dependency findings.
5. Treat schema/data migration, identity changes, volume deletion and reseeding as distinct operations. Never silently delete volumes or replace user subjects to resolve a startup error. Use the explicit-confirmation reset only when authorized.
6. Communicate useful findings and blockers, then continue independent authorized work. Delegate only when explicitly authorized by the user or applicable instructions.
7. Verify results and record exact commands/outcomes. Distinguish image builds, startup health, integration tests and browser execution. Never claim an unexecuted check passed.

## Testing and commands

Run checks appropriate to the changed behavior. Financial/security work requires meaningful regression tests, not only implementation-shaped mocks.

```sh
./gradlew build
./gradlew postgresTest
# Targeted examples:
./gradlew :libs:security-core:test :services:account-service:test
./gradlew :services:account-service:postgresTest

docker compose config --quiet
# Deployment changes only; preserve data:
docker compose up --build -d --wait --wait-timeout 600

cd frontend/internet-banking
npm ci
npm run lint
npm run typecheck
npm test
npm run build
npx playwright test --list
# Browser execution requires the running seeded stack and private credentials:
npm run test:e2e
```

Backend tests use JUnit 5, Mockito, Spring integration testing and PostgreSQL Testcontainers. Cover missing/invalid/expired/wrong-audience tokens, role/permission/scope denials, 401 versus 403, cross-customer access and blocked status. Financial tests cover duplicate and concurrent requests, rollback, ledger consistency, insufficient funds and lost-response reconciliation. Use PostgreSQL for locking, constraints and financial integration; H2 alone is insufficient. Event tests must exercise duplicates, restart persistence, broker outage, publisher retries and dead letters.

Playwright covers customer and staff journeys against the seeded demo. Supply E2E_CUSTOMER_PASSWORD, E2E_OPERATOR_PASSWORD and E2E_ADMIN_PASSWORD from private local configuration. Discovery and skipped tests are not passing browser journeys. Smoke scripts operate on synthetic local data and may change balances; read their effects before running them. No numeric coverage threshold is currently established.

## Seeding, migration and delivery

Use `scripts/init-env.py --upgrade` to append missing private configuration, `provision-dev-realm.py` to preserve subjects while updating identity configuration, and the development-only customer/account seed scripts. Fresh active customers `demo` and `demo-other` have two AZN accounts with 750.00/250.00 balances after the idempotent opening split. `operator` and `demo-admin` are staff accounts; `demo-blocked` is an extra negative scenario. Passwords belong only in private configuration. Catalogs seed two products per product family. Rerunning seeds must not refill spent balances.

Read `docs/shared-database.md` before migrating a legacy deployment. The reset script requires `--confirm-delete-minibank-data` and permanently deletes the MiniBank project's volumes; never run it merely to make a test pass.

Update README, architecture/API/demo documentation, OpenAPI/examples and verification evidence when affected. CI configuration includes Gradle and Testcontainers, frontend checks, seeded Compose journeys, Playwright and dependency scanning. CI configuration alone proves no successful run; inspect actual results. Unresolved dependency vulnerabilities, incomplete event work and large frontend bundles must remain visible when relevant.

Deliver a concise description of changed behavior, relevant files, exact verification results and material limitations. Include setup/migration/recovery instructions when required. Use focused imperative commit subjects; PRs should explain purpose, linked issues, behavioral changes, UI evidence where available and tests actually run. Respect the repository's local-demo-only boundary throughout delivery.
