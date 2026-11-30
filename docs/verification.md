# EPIC-08 verification

Checks performed on 2026-11-02 against the existing MiniBank development stack. The temporary Docker Gradle test image used the repository's pinned Gradle 8.14.3 and Java 21; no build dependencies were changed.

| Check | Result |
| --- | --- |
| Compose build and startup | All seven backend services, Keycloak, RabbitMQ, PostgreSQL databases, gateway and frontend built and became healthy |
| Development realm reconciliation | Passed; new deposit account-validation client scope applied without replacing demo user subjects |
| Account and deposit JUnit tests | Passed with pinned Gradle and Spring Boot 4 |
| Account and deposit PostgreSQL Testcontainers suites | Passed, including atomic liability credit, rollback, durable receipts, activation and outbox recovery |
| Gateway full-stack smoke | Passed for customer, account, card, transfer, loan and deposit routes, validation and health |
| Deposit live smoke | Passed after final rebuild; checked products, real funding, current-account balance change, own deposit, duplicate replay, foreign ownership and invalid term |
| Live account database reconciliation | Four deposit liabilities and four liability credits matched their current-account debit records and amounts (400.00 AZN each in aggregate) |
| DepositOpened outbox delivery | Four funded deposits produced four outbox rows, all marked published after RabbitMQ confirmation |
| Frontend Vitest / TypeScript / Vite | 15 tests passed; production bundle built (large-chunk advisory only) |
| Liquibase H2 upgrade paths | All six services passed, including legacy deposit archival and new liability tables |
| Java/YAML parsing, OpenAPI, Python syntax, Compose config | Passed |

The account PostgreSQL suite checks that one funding operation creates a single immutable debit and liability credit, duplicate posting does not debit again, and an injected liability-credit failure rolls back the current-account debit. The deposit PostgreSQL suite checks that a matching receipt is required for activation, an unknown outcome stays `REQUESTED`, a terminal rejection becomes `FAILED`, a lost response recovers from the receipt, and activation/outbox insertion occur once. The live check used separate running service databases and actual scoped Keycloak service tokens.

A broader all-module unit-test run reached transfer-service and failed eight existing H2 2.4 `CK_TRANSFER_STATE` checks in `TransferWorkflowTest`; this does not affect the PostgreSQL or live transfer flow, which passed. The card outbox test fixture was reduced to the tables it needs because the same H2 version rejected its full migration CHECK expression; the full card migration has a separate test. The customer, card, security-core and gateway unit-test tasks passed before the transfer failure. The host Gradle wrapper cannot resolve `services.gradle.org`, so pinned Gradle tasks were run in Docker. Automated browser interaction was not run; frontend build and live HTTP delivery passed.

Reproduce from the repository root:

```sh
./gradlew :services:account-service:test :services:deposit-service:test
./gradlew :services:account-service:postgresTest :services:deposit-service:postgresTest
npm test --prefix frontend/internet-banking
npm run build --prefix frontend/internet-banking
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py
python3 scripts/seed-dev-customers.py
python3 scripts/seed-dev-accounts.py
python3 scripts/smoke.py
python3 scripts/smoke-deposits.py
```

The source `AGENTS.md` was preserved, and private `.env` credentials were not copied into build images or committed.

## EPIC-12 local verification (2026-11-02)

Passed in this workspace: frontend ESLint, TypeScript typecheck, 18 Vitest tests, Vite production build; Python compilation of scripts; Compose configuration validation. Playwright discovers seven tests, including operator/admin workflows. The reset script without its required confirmation exits before invoking Docker; the destructive reset was not executed.

Not executed successfully: Gradle build (wrapper cache lock permission denied); service startup, seed execution, API journeys and Testcontainers (Docker socket access denied); Playwright browser execution (browser sandbox/runtime limitation recorded during EPIC-09); OpenAPI validation (swagger-parser module unavailable). npm audit was attempted but registry DNS resolution failed. The preceding npm install reported 17 vulnerabilities, including three high and two critical; these have not been resolved or independently revalidated. CI security checks are configured to fail on findings, not suppress them.

The new two-account seed split, reset/reseed workflow, Keycloak admin integration, new Liquibase event migrations, RabbitMQ notification consumer and full system demonstration remain unverified against a running stack. EPIC-11 audit/metrics and outage/restart verification are incomplete. No production readiness or end-to-end passing result is claimed. The Vite build also warns about a large initial bundle.

## Fresh shared-database deployment (2026-11-02)

Docker deployment completed successfully after moving schema bootstrap to the dedicated `postgres-init` container. All six domain service images, Gateway and frontend built successfully. Compose reported every long-running service healthy. Keycloak provisioning and demo customer seeding completed. The local trusted funding CLI exited successfully; authenticated Gateway requests confirmed two accounts per active customer with balances 750.00 and 250.00 AZN. Keycloak authorization requests accepted both localhost:3000 and 127.0.0.1:3000 redirect URLs. PostgreSQL table inspection confirmed populated customer, account, card, transfer, loan, deposit and keycloak schemas within minibank. These are deployment/bootstrap checks, not a claim that the complete test suite passed.

## AI-01 foundation

Passed: both AI service Docker builds; 25 targeted tests in the containerized AI test runner (16 shared security, 9 AI protocol/concurrency/input/startup tests); Compose ai-profile validation; AI OpenAPI JSON parsing. Temporary private protocol-fixture startup checks applied Liquibase to the real PostgreSQL ai_orchestrator/ai_knowledge schemas and passed an authenticated Keycloak health/chat smoke check. The fixture is not evidence of qwen3 inference and is not a product fallback. No banking service implementation was changed.

AI-01 final checks: the expanded runner passed 25 tests, including both Spring/Liquibase startup tests. Both AI service images and the updated Gateway image built successfully. With the real-model configuration restored, Gateway returned 401 without authentication and 503 for authenticated AI health while model downloads were incomplete. The temporary provider container was stopped and removed. Ollama is reachable internally and qwen3:8b/nomic-embed-text caching was started. Actual qwen3 tool execution and actual nomic inference are NOT verified: the Docker engine has only about 8 GB RAM, with roughly 4 GB already used by the banking stack. The two new AI application containers were stopped after verification to prevent scheduled probes loading the 5.2 GB chat model and risking banking availability. Increase Docker memory to at least 12 GB (more may be needed for configured context/concurrency), allow model initialization to finish, then start the AI services and run scripts/smoke-ai.py. Existing banking service containers were not stopped.

## AI-02 orchestration verification

The Docker AI test runner passed 36 tests with zero failures/skips: the existing AI/security checks plus seven real-graph routing/handoff/failure/identity tests, two durable session tests, a trusted identity HTTP test, and a real LangChain4j classifier-adapter protocol test. The orchestrator bootJar and Docker image built successfully. LangGraph4j 1.8.12 bytecode was inspected with javap, confirming StateGraph conditional edges, AgentState, CompiledGraph.invoke and CompileConfig.Builder.recursionLimit signatures used by the implementation.

A temporary private model-protocol fixture verified the rebuilt orchestrator through the existing Gateway, actual Keycloak and actual PostgreSQL: health/chat authentication, session creation and continuation, cross-customer session denial (404), trace correlation and token-shaped input rejection passed. Liquibase applied ai-orchestration-002 in the orchestrator schema. This test made no banking mutation. The fixture was removed after verification and the orchestrator was recreated with the real Ollama configuration without starting inference. Live Qwen3 classification remains unverified on the current memory-constrained Docker engine. Specialist agents and the tool/retriever node intentionally return explicit read-only AI-02 mock capability responses; real account access, retrieval and financial operations are not implemented by this epic.

## AI-03 secure banking tools (2026-11-03)

The expanded Docker AI test runner passed 65 tests with zero failures, errors or skips: service-foundation 9, ai-banking-tools 10, security-core 16, account-service 9, ai-orchestrator-service 19 and ai-knowledge-service 2. Tests include independently validated signed delegation JWTs, missing/expired/wrong-audience tokens, permission/scope denials, cross-customer ownership, fixed tool whitelists, minimal output, redirect rejection, safe-read retries, stable idempotency headers, uncertain mutation results and graph termination on authoritative denials. HTTP tests use a real local HTTP server and the Spring OAuth2 client; account Spring tests use H2. These are not PostgreSQL Testcontainers results.

Seven Docker images built successfully: customer, account, transfer, loan, deposit, Gateway and AI orchestrator. The five banking services and Gateway were redeployed and Compose reported all healthy. Development realm provisioning added the scoped AI client while preserving existing user IDs/passwords. The live `scripts/smoke-ai-tools.py` check passed against actual Keycloak and the PostgreSQL-backed services: canonical customer context, scoped service credentials plus independently validated customer JWT, cross-customer 404, missing delegation 401, wrong-target scope rejection, advisory transfer preview, unchanged balances and loan/deposit reads. It made no financial posting.

Compose AI-profile configuration, Python smoke-script compilation and account OpenAPI 3.1 validation passed. No private credentials were printed or copied into documentation. AGENTS.md remains unchanged.

Not executed for AI-03: live financial mutations, PostgreSQL Testcontainers, frontend/Playwright suites or live Qwen3 inference/tool calling. The orchestrator image is built; model-dependent startup remains subject to the Docker memory limitation documented under AI-01. No live model success or financial execution is claimed. Mutation helpers are server-only, unregistered with the LLM and disabled by default. ACCOUNT/LOAN/DEPOSIT graph reads are implemented; arbitrary free-text transfer execution and approval workflows remain outside this epic.

## AI-04 Account Agent completion (2026-11-03)

The containerized AI regression runner passed all 83 tests with no failures or skips, including 10 AccountAgent tests and the Ollama-adapter account tool protocol test. The prior transaction-history failure was fixed: DefaultToolExecutor now returns its raw result via the verified LangChain4j 1.13.0 executeWithContext API, and the application mapper handles Instant timestamps. Explicit account-selection follow-ups use trusted conversation topic context before model classification. The list-to-selection query transition was also corrected.

The orchestrator image built and was redeployed; Gateway was restarted after recreation. A live read-only check through Gateway, actual Keycloak, PostgreSQL-backed account-service and local Qwen3:8b passed: account list, multi-account clarification, first-account balance against API data, other-account balance against API data, Azerbaijani recent transactions, bounded history and masked display. No posting was performed. The reproducible check is scripts/smoke-ai-accounts.py and requires the two-account development customer plus the private development credentials. Unit/HTTP protocol tests also cover unauthorized account IDs, malformed/missing data, unavailable backends and malicious model tool requests. PostgreSQL Testcontainers and frontend browser tests were not rerun for this backend change.
