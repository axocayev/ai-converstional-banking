# Architecture — EPIC-07

## Boundaries and deployment

```mermaid
flowchart LR
    Browser[React / Ant Design] --> UI[Nginx :3000]
    Browser --> KC[Keycloak :8180]
    UI --> GW[Gateway :8080]
    GW --> C[Customer :8081]
    GW --> A[Account :8082]
    GW --> K[Card :8083]
    GW --> T[Transfer :8084]
    GW --> L[Loan :8085]
    GW --> D[Deposit :8086]
    C --> CDB[(Customer PostgreSQL)]
    A --> ADB[(Account PostgreSQL)]
    K --> KDB[(Card PostgreSQL)]
    T --> TDB[(Transfer PostgreSQL)]
    L --> LDB[(Loan PostgreSQL)]
    D --> DDB[(Deposit PostgreSQL)]
    KC --> IDB[(Identity PostgreSQL)]
```

Every application produces its own executable Spring Boot jar and uses the parameterized `infra/docker/backend.Dockerfile`. The gateway is WebFlux; domain services are Spring MVC with JPA. Dependencies are resolved at build time; services do not depend on another service's jar. The shared `security-core` library contains JWT validators, authority conversion and the common access policy; `service-foundation` provides servlet HTTP plumbing, identity resolution and scoped OAuth clients. Neither shares domain entities.

Each domain service owns a PostgreSQL instance, database, user, random password, Liquibase history, and named volume. The corresponding database network is internal and contains only that service and its database. Keycloak has a seventh, separate database. No database port is published. No foreign keys, SQL queries, entity imports, or transactions span services. JPA validates schemas; Liquibase alone changes them. Published changesets are immutable; add new changesets for subsequent changes.

RabbitMQ is available on the backend network with persistent storage and health checks. Services configure AMQP connectivity and include broker status in health. Card-service publishes CardOrdered/CardIssued and transfer-service publishes TransferCompleted through transactional outboxes with publisher confirms. No consumer or event-driven funds movement is introduced. Other workflow outboxes remain outside the implemented scope. There is no discovery server, configuration server, or orchestrator beyond Compose.

## API contracts and data

| Owner | Resource | Create behavior |
| --- | --- | --- |
| Customer | `/api/v1/customers` | Canonical UUID profile, customer number, contact fields and ACTIVE/BLOCKED status |
| Account | `/api/v1/accounts` | Open currency account with zero balance |
| Card | `/api/v1/cards/orders` | Product/account-linked REQUESTED order; scoped approval atomically creates one INACTIVE simulated card |
| Transfer | `/api/v1/transfers` | Idempotent account-owned atomic posting; durable PENDING/COMPLETED/FAILED state and reconciliation |
| Loan | `/api/v1/loans/applications` | Product quote and SUBMITTED decision; scoped approval posts through account-service and creates a loan after confirmation |
| Deposit | `/api/v1/deposits/products`, `/applications`, `/deposits` | Snapshot fixed-term product, confirm funding receipt, activate deposit and publish `DepositOpened` |

Core request resources have POST, GET collection, and GET by UUID. Cards have separate product/order/issuance/activation contracts. Loans have product/application/decision contracts and paged disbursed-loan reads. POST to the card and loan collections is retired. Collections are bounded to the latest 100 items, ordered by creation time. Persisted UUIDs are generated server-side, timestamps use `Instant`, amounts use `BigDecimal` with PostgreSQL `numeric(19,2)`, and account postings support AZN only. Other application request records retain their existing three-letter currency validation. Decimal requests allow at most 17 integer digits and two fractional digits.

Request DTOs exclude balance, status, ownership, identifiers and timestamps to prevent mass assignment. Public account creation has no monetary side effects; scoped internal account postings exclusively own all balance changes. No plaintext card credentials are stored. Referenced account UUIDs are not proof of ownership. Card orders and transfer sources call the internal account ownership endpoint using narrowly scoped client credentials; foreign accounts return 404. Internal ownership checks additionally validate delegated customer JWTs. Account-service provides atomic posting and durable authorization/outcome receipts. Transfer-service orchestrates this contract synchronously and reconciles uncertain results; loan-service now orchestrates approved disbursements with durable receipts; deposit-service now orchestrates funding against a durable account-service receipt with a matched deposit liability credit.

## Identity and request handling

The browser uses a public Keycloak client, Authorization Code and mandatory S256 PKCE. Tokens stay in memory. Nginx and Vite proxy `/api` to the gateway, avoiding browser CORS dependencies. Both gateway and services independently validate bearer signature, issuer, API audience and expiry. Human clients use the `minibank-api` audience. Internal clients receive only target-service audiences. Shared policy checks require a human role, a client permission and its granted OAuth scope for scoped actions; internal operations require SERVICE, target audience, exact scope and an allowlisted client ID. See [authentication](authentication.md).

Customer-service owns the canonical aggregate and immutable subject-to-Customer-ID registry. Its local composite foreign key ties the aggregate UUID to its Keycloak subject; no cross-service foreign key exists. Domain services resolve that mapping through authenticated HTTP and store the UUID locally. Read queries include both the signed subject and canonical Customer ID; foreign identifiers return 404. Client ownership fields are rejected. Existing EPIC-01 rows are bound on first access using only their original authenticated subject. Authentication is stateless. Health endpoints are public, with detailed health data hidden.

The gateway preserves the Authorization header and forwards a validated `X-Correlation-ID`. Services validate it again, place it in MDC, return it on responses and emit JSON request-completion logs. Reactive gateway logs use explicit structured correlation fields. Error handlers share a JSON field contract across servlet and reactive applications. Messages omit stack traces and SQL details; stack traces remain in server logs.

## Configuration and local lifecycle

Compose waits for databases, RabbitMQ and Keycloak before starting dependent services, then waits for services before the gateway and UI. Persisted named volumes survive `down`. Credentials are environment variables, never build arguments. `.env` is ignored; the generator creates it exclusively with mode `0600`. Existing `AGENTS.md` is preserved.

Local HTTP, loopback bindings, Keycloak `start-dev` and an isolated public password-grant smoke client keep setup simple. The browser client does not permit password grants. Public deployment requires TLS, production Keycloak configuration, removal of the smoke client, workflow role authorization and operational secret management. These are deployment changes, not extra EPIC-01 infrastructure.

## Validation strategy

Each domain security/smoke test loads its Spring application and Liquibase schema, validates health and unauthenticated rejection, creates a record, retrieves it, rejects invalid input, preserves correlation IDs and proves cross-user isolation. The gateway test boots an HTTP server and checks health plus authentication on all six resource prefixes. Frontend tests check token refresh, authorization/correlation headers and validation error presentation.

`python3 scripts/smoke.py` exercises the real Compose stack: seven health endpoints, a Keycloak-issued token, all six authenticated gateway routes, PostgreSQL persistence, validation, unknown UUIDs, correlation and frontend delivery. It creates synthetic records without executing monetary operations. Run it and `python3 scripts/smoke-auth.py` after startup. Offline test fixtures exercise genuine signature validation with ephemeral keys, never an application token issuer.

## Version references

- [Spring Cloud compatibility matrix](https://spring.io/projects/spring-cloud/): Cloud 2025.1 supports Boot 4.0.
- [Spring Boot Gradle plugin](https://docs.spring.io/spring-boot/4.0/gradle-plugin/getting-started.html): Boot 4.0.9 is pinned here with Gradle 8.14.3 and Java 21.
- [Gateway route configuration](https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webflux/configuration.html): routes use `spring.cloud.gateway.server.webflux.routes`.

See [customer management](customer-management.md) for profile DTOs, operator scopes, blocking, audit transitions, legacy migration, samples and PostgreSQL Testcontainers checks.

See [accounts and ledger](account-ledger.md) for the account-owned transaction boundary, append-only subledger, concurrency controls, migration and internal posting contracts.

See [card ordering](card-ordering.md) for product seeds, canonical ownership checks, scoped approval, synthetic-only identifiers, immutable audit records and RabbitMQ outbox delivery guarantees.

See [internal transfers](internal-transfers.md) for stable operation IDs, exact durable authorizations, terminal rejection receipts, token-free reconciliation and the confirmed-success completion outbox.

See [loan products and applications](loan-products-applications.md) for quote snapshots, nominal-rate annuity estimates, scoped operator/admin decisions, immutable audit and loan/disbursement consistency. Loan-service has no account database access.

## Deposit funding boundary

A customer submission stores a stable deposit application and account operation ID. Account-service authenticates a delegated customer proof for new authorizations and records authorization durably. The account debit, immutable current-account ledger debit, deposit liability and immutable liability credit commit in one PostgreSQL transaction. Deposit-service reads a caller-scoped receipt and confirms both legs before activation. Its own database contains contract terms, status and an outbox; it never writes account-service tables. Unknown outcomes remain pending for scheduled reconciliation. See [deposit flow](deposit-products-opening.md).

## MVP delivery boundary

Customer UI, operator scope and admin product/user operations use Gateway routes. Every service validates bearer authentication independently. Customer ownership derives from canonical identity, while staff assignments are signed Keycloak claims. Each service owns its schema in the shared minibank database; current-account postings and their immutable ledger entries commit in account-service alone. Demo initialization uses a local opt-in CLI and idempotent postings, followed by an idempotent transfer to split opening funds across two accounts.

Compose uses named database and broker volumes and health-based startup dependencies. A development reset deliberately erases those volumes and recreates identities; it is never an ordinary startup action. CI configuration includes unit tests, PostgreSQL Testcontainers, seeded API journeys and browser journeys, with separate dependency scans. Local verification results and unverified gaps are recorded in `docs/verification.md`. RabbitMQ observability/audit work remains incomplete; no delivery guarantee should be inferred from CI configuration alone.

## Shared database revision

The deployment now uses one PostgreSQL database with service-specific schemas and restricted login roles. JDBC currentSchema and role search paths keep Liquibase and ORM tables in their owning namespace. Cross-schema queries and foreign keys are prohibited. See [migration and deployment](shared-database.md). This deployment revision supersedes earlier references to a separate database container per service.

## AI-01 optional foundation

Gateway adds authenticated `/api/v1/ai/**` routing to ai-orchestrator-service. A stateless LangGraph4j graph invokes a LangChain4j qwen3:8b assistant with only a safe currency diagnostic tool. ai-knowledge-service owns nomic-embed-text embedding configuration and readiness; no knowledge ingestion or financial tool execution is introduced. The two services have independent Liquibase histories and restricted roles in `ai_orchestrator` and `ai_knowledge` schemas. The DTO-only ai-common module and ai-banking-tools module contain no banking domain entities. Ollama has a persistent model volume and no published host port. See [AI startup and contracts](ai-foundation.md).
