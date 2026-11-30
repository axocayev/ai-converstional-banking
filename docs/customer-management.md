# EPIC-03 — Customer management

## Aggregate and ownership

`Customer` owns a canonical UUID, immutable `keycloakUserId` and `customerNumber`, first/last names, normalized contact email, optional E.164 phone, `ACTIVE`/`BLOCKED` status, UTC timestamps and an optimistic version. API DTOs are immutable Java records; controllers never serialize JPA entities.

Self-service reads the subject from the validated `JwtAuthenticationToken` in Spring Security's context. Request bodies cannot set an ID, subject, customer number, status or timestamps. Ownership parameters are rejected, and customer headers are ignored. A mutable contact email does not change the Keycloak login identity or establish ownership.

Customer-service owns both its aggregate and the existing subject-to-UUID registry. Registration uses that canonical UUID, preserving existing financial-service ownership links. `POST /api/v1/customers` creates exactly one profile per subject; a repeat returns 409. `GET /api/v1/me` remains the authentication identity endpoint and may return a reserved Customer ID before registration; financial access requires an actual ACTIVE profile.

## API

| Endpoint | Authorization and behavior |
| --- | --- |
| `GET /api/v1/customers/me` | CUSTOMER; own profile only, including BLOCKED |
| `PATCH /api/v1/customers/me` | CUSTOMER; ACTIVE only; contact fields and current `version` |
| `GET /api/v1/customers/{id}` | BANK_OPERATOR plus `customers:read` permission **and** OAuth scope |
| `PATCH /api/v1/customers/{id}/status` | BANK_OPERATOR plus both `customers:read` and `customers:manage` permissions/scopes |
| `GET /internal/v1/customers/{id}/eligibility` | SERVICE, customer-service audience, `internal:customers:eligibility` scope, allowlisted client |
| `POST /api/v1/customers` | CUSTOMER; registration with server-assigned identity and number |
| `GET /api/v1/customers` | Compatibility collection containing only the caller's profile |

ADMIN does not implicitly grant bank-operator privileges. Internal eligibility is available only to account, card, transfer, loan and deposit service clients. The gateway denies internal paths. UUIDs never serve as proof of ownership.

PATCH requires a nonnegative `version` and at least one non-null contact field. Omitted/null fields are unchanged; null cannot clear the phone. Blank names, invalid email and non-E.164 phones are rejected. Immutable/unknown properties produce 400. A stale version returns 409 rather than silently overwriting another update. Reload after a conflict. Customer numbers use a database sequence (`MB` plus at least ten digits); gaps are expected and numbers are not reused.

The machine-readable [OpenAPI 3.1 specification](openapi/customer-service.openapi.json) and [HTTP examples](examples/customers.http) describe requests, DTOs, scopes and errors. Direct-service examples default to port 8081; this workspace's private configuration uses 18081.

## Blocking rules and errors

- A blocked customer may authenticate, read current-user identity and view their own profile.
- Blocked customers cannot edit their profile or access financial-service APIs. The identity-resolution contract checks ACTIVE status on every call; consumers preserve the customer error instead of masking it as a service outage.
- Operators may inspect blocked profiles and reactivate them with scoped status-management permission, a reason and the expected version. Each actual transition writes an audit row containing previous/new status, reason, operator subject and timestamp in the same transaction. Repeating the same status with the current version is idempotent.
- Loan approval checks internal customer eligibility, including for existing loans. A missing or blocked customer cannot be approved. Review remains available to authorized operators.
- Eligibility for an existing ACTIVE customer is 200 with `eligible=true`; BLOCKED is 200 with `eligible=false` and `reason=CUSTOMER_BLOCKED`. A missing UUID is 404.

All errors use the existing timestamp/status/code/message/path/correlationId/fieldErrors envelope:

| Status/code | Meaning |
| --- | --- |
| 401 `UNAUTHORIZED` | Missing/invalid JWT |
| 403 `FORBIDDEN` | Role, permission, scope or caller restriction |
| 403 `CUSTOMER_BLOCKED` | Profile modification or financial operation is blocked |
| 404 `CUSTOMER_NOT_FOUND` | Required aggregate does not exist |
| 409 `CUSTOMER_ALREADY_EXISTS` | Duplicate profile registration |
| 409 `CUSTOMER_EMAIL_IN_USE` | Contact email conflicts after normalization |
| 409 `CUSTOMER_VERSION_CONFLICT` | Stale or concurrent modification |
| 400 `VALIDATION_FAILED` / `INVALID_REQUEST` | Invalid or forbidden fields |
| 503 | Upstream customer authorization is unavailable; never bypassed |

## Database upgrade

Liquibase changesets 001–003 remain unchanged. Changeset 004 retains the previous table as `customer_profiles_legacy`, migrates the earliest profile per subject to its existing canonical UUID, splits legacy names and normalizes email. All original rows remain available for explicit reconciliation. A single-word legacy name receives last name `Customer`; the exact original remains archived. Existing subject mappings and other services' UUID references do not change.

Normalized email, Keycloak subject and customer number have unique constraints. Status and email-normalization checks are enforced in PostgreSQL. Audit and registry foreign keys are local to customer-service's database; no other service database is accessed. Persisted profile timestamps are stored and returned at microsecond precision. Changeset 005 strengthens the local registry link with a composite subject/UUID foreign key.

If different canonical customers share a normalized email, the migration halts **before changing the table**. Correct that contact-data conflict explicitly and rerun Liquibase; no synthetic replacement email or silent customer deletion is performed. Diagnostic SQL, executed only in the customer database:

```sql
SELECT lower(trim(email)), count(*)
FROM (SELECT email, row_number() OVER
      (PARTITION BY owner_subject ORDER BY created_at, id) AS position_in_subject
      FROM customers) canonical
WHERE position_in_subject = 1
GROUP BY lower(trim(email)) HAVING count(*) > 1;
```

## Development samples

```sh
python3 scripts/init-env.py --upgrade
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py
python3 scripts/seed-dev-customers.py
python3 scripts/smoke-customers.py
```

The dev-only realm adds a third CUSTOMER scenario and the new operator/internal scopes. [Sample inputs](../infra/docker/keycloak/dev/customer-samples.json) define two active scenarios and one blocked scenario. Seeding obtains real Keycloak tokens, then creates profiles through the public API and blocks the designated sample through the operator API. No Keycloak UUID is invented or hardcoded in SQL. Existing contact data and operator decisions are preserved; rerunning the script does not unblock existing customers. Credentials remain in private local configuration.

## Tests

```sh
./gradlew test
./gradlew :services:customer-service:postgresTest
npm test --prefix frontend/internet-banking
npm run build --prefix frontend/internet-banking
```

Ordinary tests include aggregate/service JUnit tests and the Spring HTTP contract against Liquibase-managed H2. `postgresTest` requires Docker and runs the same HTTP/authorization contract against PostgreSQL 17 through Testcontainers, plus unique/check constraints, legacy migration and concurrent-update tests. It does not silently skip when Docker is unavailable. Tests cover missing/blocked customers, role/permission/scope combinations, internal callers, subject/UUID tampering, partial updates, audit transitions and stale versions. Shared-client tests verify error propagation, and loan tests verify that ineligible customers cannot be approved.

See [verification](verification.md) for executed checks. Testcontainers uses its [PostgreSQL module](https://java.testcontainers.org/modules/databases/postgres/) with the Spring Boot-managed dependency versions.

Optional specification validation: install `@apidevtools/swagger-parser` in a temporary tooling directory and run `scripts/validate-openapi.cjs` with that directory on `NODE_PATH`. The specification was validated during implementation.
