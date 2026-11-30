# MiniBank

An Internet Banking MVP with OIDC, role/scoped authorization and customer ownership: Java 21, Spring Boot 4.0.9, Spring Cloud 2025.1.4 Gateway, Gradle Kotlin DSL, PostgreSQL 17, Liquibase, RabbitMQ, Keycloak, and React / TypeScript / Vite / Ant Design.

## Database deployment

PostgreSQL uses one `minibank` database with an isolated schema and login per service, including Keycloak. Existing deployments must follow [the data-preserving migration procedure](docs/shared-database.md) before starting the new Compose configuration. Legacy volumes are retained.

## Start locally

Install Docker Engine/Desktop with Compose v2. Allocate approximately 8 GB RAM for the complete demo. The Docker build supplies Java and Node; host installations are optional.

```sh
python3 scripts/init-env.py
# Read DEMO_USER_PASSWORD from .env for the demo login; keep this file private.
docker compose config --quiet
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py   # Also updates existing realms without changing user subjects.
python3 scripts/seed-dev-customers.py
python3 scripts/seed-dev-accounts.py   # Local CLI: initialize demo funds once per account.
python3 scripts/smoke.py
python3 scripts/smoke-auth.py
python3 scripts/smoke-customers.py
python3 scripts/smoke-ledger.py
python3 scripts/smoke-cards.py
python3 scripts/smoke-transfers.py
python3 scripts/smoke-loans.py
python3 scripts/smoke-deposits.py
```

Open **http://localhost:3000**. Development usernames are defined in the dev-only realm import; read their generated passwords only from private `.env`. The browser uses Keycloak Authorization Code with PKCE. Keycloak imports the realm and demo user on its first startup. The smoke scripts create synthetic records on every run. For an existing EPIC-01 checkout, run `python3 scripts/init-env.py --upgrade` before Compose to append missing configuration without changing existing secrets. Do not delete the identity database to upgrade: changing user subjects would orphan existing ownership links.

Stop with `docker compose down`; named volumes retain data. To intentionally erase all demo databases, identity state, and broker data, use `docker compose down -v`.

## Repository layout

| Path | Responsibility |
| --- | --- |
| `apps/api-gateway` | Reactive JWT-secured gateway, six static routes |
| `services/{customer,account,card,transfer,loan,deposit}-service` | Independently executable applications, owned entities, migrations, tests |
| `libs/security-core` | Shared JWT validation, authority conversion, role/scope policy; no entities |
| `libs/service-foundation` | Servlet security, ownership helpers, scoped OAuth clients, errors and correlation |
| `frontend/internet-banking` | Customer banking workspace plus scoped operator and admin portal |
| `infra/docker` | Backend Dockerfile and development-only Keycloak realm import |
| `scripts` | Random local credential generation and full-stack smoke checks |
| `docs` | Architecture, API examples, verification report |

## Ports

All host bindings are restricted to loopback. PostgreSQL and AMQP have no host port mappings. Override `{CUSTOMER,ACCOUNT,CARD,TRANSFER,LOAN,DEPOSIT}_PORT` in private `.env` if a domain-service host port is occupied; internal routing is unchanged. This workspace uses `CUSTOMER_PORT=18081` because another project already occupies 8081.

| Component | Host URL / port |
| --- | --- |
| Internet Banking | http://localhost:3000 |
| API Gateway | http://localhost:8080 |
| Customer / Account / Card | 8081 / 8082 / 8083 |
| Transfer / Loan / Deposit | 8084 / 8085 / 8086 |
| Keycloak and administration | http://localhost:8180 |
| RabbitMQ management | http://localhost:15672 |

Every backend exposes `/actuator/health` without authentication. All `/api/v1/**` endpoints require a bearer token. Gateway health describes the gateway itself; use the smoke script to verify downstream services.

## Environment configuration

`python3 scripts/init-env.py` creates `.env` with distinct random database passwords and refuses to overwrite an existing file. Alternatively copy `.env.example` to `.env` and replace every `CHANGE_ME`. No secret is embedded in source or images.

- `{CUSTOMER,ACCOUNT,CARD,TRANSFER,LOAN,DEPOSIT}_DB_USER` / `_DB_PASSWORD`: credentials for the corresponding database container and service only.
- `KEYCLOAK_DB_USER`, `KEYCLOAK_DB_PASSWORD`: separate identity database credentials.
- `KEYCLOAK_ADMIN`, `KEYCLOAK_ADMIN_PASSWORD`: bootstrap administration credentials.
- `DEMO_USER_PASSWORD`, `DEMO_OTHER_CUSTOMER_PASSWORD`, `DEMO_OPERATOR_PASSWORD`, `DEMO_ADMIN_PASSWORD`, `DEMO_BLOCKED_CUSTOMER_PASSWORD`: development-only user passwords; only applied when creating users.
- `{ACCOUNT,CARD,TRANSFER,LOAN,DEPOSIT}_SERVICE_CLIENT_SECRET`: distinct confidential service-client secrets, used by that service and Keycloak. Standalone services additionally require `INTERNAL_CLIENT_ID`, `INTERNAL_CLIENT_SECRET`, `OAUTH_TOKEN_URI`, `CUSTOMER_SERVICE_URL`, and, for card/transfer/loan/deposit, `ACCOUNT_SERVICE_URL`.
- `RABBITMQ_USER`, `RABBITMQ_PASSWORD`: local broker credentials.
- Standalone services accept `DB_URL`, `DB_USER`, `DB_PASSWORD`, `SERVER_PORT`, `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD`, `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`, and `JWT_AUDIENCE` (default `minibank-api`).
- The gateway accepts `{CUSTOMER,ACCOUNT,CARD,TRANSFER,LOAN,DEPOSIT}_SERVICE_URL` plus the JWT settings. Defaults target local service ports.
- Frontend optional build-time setting: `VITE_KEYCLOAK_URL` (default `http://localhost:8180`). It is a public URL, never a secret.

Compose configures the public JWT issuer as `http://localhost:8180/realms/minibank`, with internal signing-key retrieval through `http://keycloak:8080`. Use **localhost**, rather than a LAN address or `127.0.0.1`, in the browser to match registered redirects and issuer.

## Build and test

For host builds install **JDK 21** and **Node 22.12+**. Set `JAVA_HOME` to JDK 21 if a newer Java is your system default.

```sh
./gradlew build                       # All backend jars, cryptographic policy, OAuth-client and application tests
./gradlew :services:account-service:test
./gradlew :services:account-service:postgresTest   # Concurrency, rollback, replay and ledger integrity
./gradlew :services:card-service:postgresTest      # Card HTTP contract, order/approval races and migration
./gradlew :services:transfer-service:postgresTest  # Two real HTTP services, separate PostgreSQL databases and recovery
./gradlew :services:loan-service:postgresTest      # Quotes, scoped decisions, real ledger credits and recovery
./gradlew :services:deposit-service:postgresTest   # Funding receipts, activation and outbox with PostgreSQL
./gradlew :services:customer-service:postgresTest  # PostgreSQL 17 Testcontainers; requires Docker
./gradlew :apps:api-gateway:bootJar
cd frontend/internet-banking
npm ci
npm test
npm run build
npm run dev                          # http://localhost:5173; /api proxies to :8080
```

The Gradle wrapper pins 8.14.3. Backend tests use JUnit Jupiter, ephemeral test-only RSA keys, MockMvc / WebTestClient and Liquibase-managed H2 in PostgreSQL mode. They verify token signature/issuer/audience/lifetime, 401 versus 403, role and scope restrictions, startup, validation, persistence and ownership. No test signing key or token issuer is included in application jars. H2 does not replace PostgreSQL validation: run `python3 scripts/smoke.py` against Compose to test the real databases, broker health, identity, gateway routes, and frontend delivery. No numeric coverage threshold is imposed.

The frontend manifest pins direct versions and commits `package-lock.json`; Docker and local verification use `npm ci`.

To run a service outside Docker, supply its own reachable PostgreSQL database and the environment variables above, then run `./gradlew :services:customer-service:bootRun`. Compose databases are deliberately private, so this requires a separate local database or an explicit local Compose override. Running the frontend on the host against the Compose gateway needs no override.

## API scope

Customer profiles use `GET/PATCH /api/v1/customers/me`; `GET /api/v1/customers/{uuid}` is operator-only. Cards use `/api/v1/cards/products`, `/orders`, and scoped decisions. Transfers use `/api/v1/transfers`; loans use `/api/v1/loans/applications` and `/api/v1/loans`. Deposits use `GET /api/v1/deposits/products`, `POST/GET /api/v1/deposits/applications`, and `GET /api/v1/deposits`. The customer UI connects these APIs; `GET /api/v1/me` exposes current identity. Public records are scoped by the validated token subject and canonical Customer ID; foreign records return `404`. Request bodies are in [docs/api-examples.json](docs/api-examples.json).

Account-service owns every current-account balance and the immutable current-account ledger. Deposit funding writes a matching bank deposit liability credit in the same PostgreSQL transaction as the current-account debit. Deposit-service stores the contractual product/rate/term snapshot, confirmed funding receipt, deposit account and `DepositOpened` outbox; it never connects to account-service's database. Unknown funding outcomes remain `REQUESTED` for reconciliation. The deposit is `ACTIVE` only after a matching debit and liability credit are confirmed. Maturity balance is a simple-interest quote; no interest accrual, payout, early withdrawal or rollover is implemented. See the [deposit guide](docs/deposit-products-opening.md) and [OpenAPI](docs/openapi/deposit-service.json).

All errors carry `timestamp`, `status`, `code`, `message`, `path`, `correlationId`, and `fieldErrors`. Send `X-Correlation-ID` using 1–64 ASCII letters, digits, `_` or `-`; invalid values are replaced. The gateway forwards it and all backends return it. Console logs use Logstash JSON.

Optional browser verification uses `scripts/smoke-browser.cjs` with Playwright Core 1.58.2 and a Chromium executable (`CHROME_PATH`). It checks real PKCE sign-in, role-based routing, expired-session recovery, all three workspaces, logout and browser token storage. See the [authentication guide](docs/authentication.md).

## Troubleshooting

- **Unhealthy container:** inspect `docker compose ps` and `docker compose logs --tail=100 <service>`. A database or RabbitMQ failure makes its service health fail. Dependency ordering waits for readiness.
- **Build cannot download:** permit Maven Central, Gradle Plugin Portal, services.gradle.org, npm, Docker Hub, and quay.io. Initial builds need network access. See [verification results](docs/verification.md) for authoring-environment limitations.
- **Gradle native/daemon errors:** set a writable `GRADLE_USER_HOME` and JDK 21. A sandbox that blocks loopback sockets cannot run a Gradle daemon or server smoke tests.
- **401 after changing Keycloak settings:** verify issuer, signing-key URL, and token expiry. Sign out and sign in again. Existing realms are not replaced by import on restart; use `python3 scripts/provision-dev-realm.py` to apply the development configuration while preserving user subjects.
- **Changed credentials fail:** database and broker bootstrap credentials apply to fresh volumes. Rotate existing credentials in the running product or deliberately reset demo volumes; editing `.env` alone does not rotate persisted credentials.
- **Login fails:** inspect Keycloak logs and use the original `DEMO_USER_PASSWORD`; changing the import file does not update existing users. The `minibank-smoke` password-grant client exists for local automated checks only.
- **Port conflict / Docker socket permission:** free the listed loopback ports and run Docker in an environment with socket access. Use the domain service's `_PORT` setting for a binding conflict; do not change database isolation to work around application connectivity errors.

See [architecture](docs/architecture.md) for service boundaries and limitations. Keycloak `start-dev`, HTTP, and the smoke password-grant client are intended for local demonstration, not public deployment.

Customer blocking immediately denies financial API access while permitting profile reads; scoped internal eligibility checks also guard loan approval. Development seeding provides active and blocked profiles linked through real Keycloak subjects.

See [authentication and authorization](docs/authentication.md) for the role/permission matrix, service-token boundaries, upgrade steps and test coverage.

See [accounts and ledger](docs/account-ledger.md) for transaction guarantees, delegated ownership proof, replay contracts, exact decimal strings, development funding, and [account OpenAPI](docs/openapi/account-service.openapi.json). The Accounts workspace includes balances and paged transaction history.

EPIC-05 adds Standard Debit and Premium Debit products, idempotent orders, scoped operator approval/rejection, simulated issuance/activation, audit and a confirmed RabbitMQ outbox. Set `CARD_EVENTS_ENABLED=false` to retain events without publishing; `CARD_OUTBOX_DELAY_MS` defaults to 2000. Re-run realm provisioning for `cards:approve` and `internal:accounts:cards:validate`. Legacy request rows migrate to orders with their IDs preserved; old `POST /api/v1/cards` is retired. See [card API](docs/openapi/card-service.openapi.json) and [examples](docs/examples/cards.http).

EPIC-06 requires `Idempotency-Key` on transfer creation. It adds stable operation IDs, durable account authorization/outcome receipts, synchronous atomic funds movement, token-free reconciliation of authorized work, and a TransferCompleted outbox. Ambiguous outcomes remain PENDING. See [internal transfers](docs/internal-transfers.md), [OpenAPI](docs/openapi/transfer-service.openapi.json), and [example requests](docs/examples/transfers.http). Legacy request-only transfers become FAILED / LEGACY_NOT_POSTED and are never automatically executed.

EPIC-07 adds Personal/Express loan products, paged applications and loan balances, BigDecimal annuity estimates, immutable rate/decision history, admin/operator approval and safe disbursement reconciliation. See [loan guide](docs/loan-products-applications.md), [OpenAPI](docs/openapi/loan-service.openapi.json), and [requests](docs/examples/loans.http). Reconcile the dev realm for the ADMIN loan authority and loan-service eligibility scope. Old request-only loan rows are archived and never automatically credited. The Loans and staff workspaces use the new APIs.

EPIC-08 adds Standard/Premium deposit products, idempotent customer applications, explicit liability accounting, receipt-based recovery, and durable DepositOpened events. Run `python3 scripts/provision-dev-realm.py` on existing development realms to add the deposit account validation scope. `DEPOSIT_RECONCILIATION_ENABLED` and `DEPOSIT_EVENTS_ENABLED` default to true; set either to false locally to pause that worker without deleting state.

### Internet banking frontend (EPIC-09)

The React workspace at `http://localhost:3000/banking` now has routed overview, account ledger, transfer review and confirmation, virtual card ordering, loan and deposit calculators and applications, and profile editing. It uses only Gateway data; Keycloak tokens stay in memory. See [frontend instructions](frontend/internet-banking/README.md) for Vite environment variables and Playwright setup. From `frontend/internet-banking`, run `npm test`, `npm run build`, and `npm run test:e2e` (the latter requires a running Compose stack and a private demo password).

### Staff portal (EPIC-10)

`/operator` provides scoped customer search and summaries, loan/card review, and read-only transfer/deposit status. `/admin` adds product and exact-user role/scope management. Run the local realm upgrade and sample assignment steps in [operator and admin documentation](docs/operator-admin.md). `KEYCLOAK_ADMIN_SERVICE_SECRET` stays in private `.env` and is used only by customer-service.

## MVP delivery checks

Follow [the demo guide](docs/demo-guide.md) for a clean setup, known seeded balances, customer/operator walkthrough, and the explicit-confirmation reset command. [API overview](docs/api.md) links the service contracts. `python3 scripts/demo-smoke.py` exercises seeded API journeys and changes synthetic balances. CI runs Gradle/JUnit and PostgreSQL Testcontainers, frontend lint/typecheck/tests/build, Playwright against Compose, npm audit and Trivy dependency scanning. A configured CI job is not evidence of a passing run; see [verification](docs/verification.md).

## AI contributor instructions

See [project-wide agent instructions](docs/agent-instructions.md) for architecture, libraries, security, banking invariants, agent responsibilities, testing and delivery requirements.

For conversational banking and transfer-approval work, read the repository-local [MiniBank Agents skill](skills/minibank-agents/SKILL.md). Its scope includes trusted tools, English/Azerbaijani parsing, immutable approval actions, recovery, UI behavior and verification.

## Optional AI foundation

Use `docker compose --profile ai up --build -d` for private Ollama, qwen3:8b chat/tool calling and nomic-embed-text embeddings. Read [AI startup, contracts and verification](docs/ai-foundation.md) before enabling the profile; model downloads and inference require additional disk, RAM and startup time.

## AI-02 orchestration

The AI chat endpoint now uses subject-bound sessions and real LangGraph4j conditional routing across seven injected read-only mock agents. See [graph diagram, identity rules, retries and tests](docs/ai-orchestration.md). No financial action is executed.

## AI-03 secure banking tools

See [trusted contexts, delegated OAuth, tool allowlists and read/mutation separation](docs/ai-banking-tools.md). Live read tools use existing service ownership rules; financial operations remain server-only, disabled by default, and excluded from LLM registration.

Local PostgreSQL clients can connect to `127.0.0.1:5432`, database `minibank`, using the credentials in `.env`. Set `POSTGRES_PORT` to change the host port. PostgreSQL is bound to localhost only; its named data volume is preserved when applying port changes.

AI-07 connects the Transfer Agent to durable preparation and explicit human approval. React displays masked previews; only the authenticated confirmation endpoint can execute the immutable action. Stable transfer keys, atomic claims and authoritative receipts protect retries and uncertain outcomes. Generic AI mutation tools remain disabled. See [Transfer Agent approval](docs/ai-transfer-agent.md) for API contracts, recovery, optional bank step-up configuration and tests.

## AI-08 bank documents and pgvector retrieval

Admin-only scanned PDF/DOCX/TXT/Markdown ingestion, versioned publication/reindex/deletion, Ollama embeddings and access-filtered pgvector retrieval are implemented in `ai-knowledge-service`. Chat displays cited excerpts without persisting document text. See [setup, APIs, security and evaluation](docs/ai-knowledge-rag.md) and [OpenAPI](docs/openapi/ai-knowledge.json). Seed with `python3 scripts/seed-knowledge.py`; measure small-set recall with `python3 scripts/evaluate-retrieval.py --hybrid`.

Document answers now use [bounded verification and feedback](docs/ai-feedback-verification.md): one evidence-refinement retry, source checks, owned Helpful/Not helpful votes and an admin review panel. Feedback does not change documents or grant financial authority.
