# EPIC-06 — Internal money transfers

## Customer API

`POST /api/v1/transfers`, `GET /api/v1/transfers` and `GET /api/v1/transfers/{id}` require CUSTOMER plus the `transfers:create` permission and OAuth scope. Customer identity comes from the validated Keycloak subject and canonical customer-service mapping. Query/body ownership fields are rejected; foreign transfer IDs return 404. GET is read-only and lists the latest 100 owned transfers.

POST accepts source/destination UUIDs, positive AZN amount and currency. Amounts allow at most 17 integer digits and two fractional digits without rounding; responses serialize money as decimal strings. Source ownership is independently checked by account-service using delegated customer JWT proof. The destination can belong to any active MiniBank customer. Both account rows must exist, be ACTIVE, differ, and use AZN. Account-service rechecks account status and balances under its financial locks and rejects insufficient funds or destination overflow.

Require `Idempotency-Key: [A-Za-z0-9._:-]{1,128}`. Keys are scoped to the signed subject; `legacy:` is reserved. Identical retries return the same transfer/operation/reference at its current state. Changing account, amount or currency with the same key returns 409. Distinct keys intentionally create distinct transfers. A per-subject database lock and unique subject/key constraint serialize simultaneous submissions.

Retries reuse the stored transfer without repeating the source ownership lookup or acquiring the creation lock. PENDING retries may resume the original operation; COMPLETED and FAILED outcomes are final. Amounts are compared numerically, so `1.2` and `1.20` identify the same request. Keep the original key when retrying after a timeout; generating a new key requests another transfer.

| Response | Meaning |
| --- | --- |
| `201` + transfer | Ledger posting is confirmed; status COMPLETED |
| `202` + transfer | Durable PENDING; posting outcome is not yet final |
| `4xx` + standard ApiError | Invalid request/access or confirmed business rejection |
| `Location` header | Resource URI; also present when a final FAILED transfer was created |

A FAILED resource includes `failureCode` and `failureHttpStatus`; a PENDING `failureCode` is diagnostic and **does not establish that money did not move**. `completedAt` is the confirmed account booking time. Use [OpenAPI](openapi/transfer-service.openapi.json) and [requests](examples/transfers.http).

## Financial boundary and recovery

```mermaid
sequenceDiagram
    participant C as Customer
    participant T as Transfer service / DB
    participant A as Account service / DB
    C->>T: POST + JWT + Idempotency-Key
    T->>A: Scoped source ownership check + delegated JWT
    T->>T: Commit PENDING, stable operationId and reference
    T->>A: Query durable outcome
    T->>A: POST exact operation + scoped token + initial delegated JWT
    A->>A: Commit immutable authorization (no JWT retained)
    A->>A: One transaction: lock intent/accounts, debit + credit + ledger + POSTED receipt
    T->>A: Query confirmed outcome
    T->>T: One transaction: COMPLETED + TransferCompleted outbox
    T-->>C: 201 + Location
```

Account-service alone mutates balances. It uses the existing single PostgreSQL transaction, sorted account row locks, optimistic version checks, append-only debit/credit ledger, deferred reconciliation constraints and unique operation/key/reference protections. RabbitMQ is never a funds-movement mechanism. There is no distributed database transaction or cross-service SQL.

The account transfer API now durably records `AUTHORIZED`, `POSTED` or `REJECTED` in `transfer_posting_intents`. A new authorization requires the original validated customer JWT, source ownership and eligibility. It binds exact operation ID, transfer UUID, posting key, payload hash, actor, canonical owners and signed service caller. No bearer or refresh token is stored. Recipient-not-found/blocked decisions can produce a rejected receipt after source authority is established.

An exact previously authorized operation may be retried by transfer-service using client credentials without customer proof. It cannot change accounts, amount, currency, actor or reference. The same `internal:accounts:transfers:post` scope and account-service audience apply; other callers cannot create or replay these operations. Customer eligibility is checked again before executing authorized work. Logout does not cancel an already accepted authorization; blocking a customer rejects still-unposted work. Eligibility checks occur before local financial locks, so customer status is not atomically locked across services.

`GET /internal/v1/account-operations/transfers/{operationId}/outcome` accepts only transfer-service with SERVICE, account-service audience and `internal:accounts:operations:read`. A POSTED receipt commits with both balances and ledger entries. A REJECTED receipt is durable and terminal: replenishing an insufficient account later cannot turn the original failed request into an unexpected debit. SQL/infrastructure failures roll back the posting and leave authorization retryable. PostgreSQL protects intent identity/final outcomes and rejects a positive receipt without the matching ledger operation.

Transfer-service treats disconnects, timeouts, unexpected 4xx/5xx and missing receipts as uncertain. It marks FAILED **only from a matching durable REJECTED receipt**, and COMPLETED only after validating operation/reference/type and both ledger legs. Account-service 404 is absence of a known receipt, not proof of failure.

A database lease (60 seconds) fences concurrent workers; stale responses cannot finalize a newer lease. Reconciliation queries outcomes and retries exact AUTHORIZED operations. Stable operation IDs make retries safe even if a slow earlier call outlives its lease. COMPLETED and its unique completion event commit together; a local outbox failure leaves PENDING and can recover from the confirmed account receipt.

If a crash happened before account-service persisted authorization, the background worker cannot manufacture customer authority. The transfer remains PENDING with `AUTHORIZATION_REQUIRED`; the customer must sign in and repeat the exact POST with the same key. After `TRANSFER_AUTHORIZATION_TTL` the worker asks account-service to refuse the operation (`POST /internal/v1/account-operations/transfers/expire`). That durable REJECTED receipt (`AUTHORIZATION_EXPIRED`) marks the transfer FAILED and blocks any late authorization; an authorization or posting that already exists wins instead. This also covers a token expiring before initial authorization. GET never initiates or authorizes a debit. No accepted authorization or terminal receipt is automatically discarded.

## Completion events and configuration

TransferCompleted schema version 1 contains event/time, transfer/operation/customer/account UUIDs, exact decimal amount, currency and public reference. It is durably enqueued only after confirmed financial success. The publisher sends persistent JSON to durable topic exchange `minibank.transfers`, routing key `transfer.completed`, with durable demo queue `minibank.transfers.events` bound to `transfer.#`. It marks delivery only after broker ACK without a mandatory return; failures retain the event and retry with backoff. Consumers must deduplicate event UUIDs: delivery is at least once, including a crash after ACK and before the delivery marker commits.

| Environment setting | Default |
| --- | --- |
| `TRANSFER_EVENTS_ENABLED` | `true`; false retains the outbox and disables publishing/Rabbit health |
| `TRANSFER_RECONCILIATION_ENABLED` | `true`; independent of RabbitMQ |
| `TRANSFER_RECONCILE_DELAY_MS` | `5000` |
| `TRANSFER_AUTHORIZATION_TTL` | `15m`; how long an unauthorized transfer may stay PENDING |
| `TRANSFER_OUTBOX_DELAY_MS` | `2000` |

HTTP connect/read timeouts are 3/20 seconds. Reconciliation backs off up to 160 seconds; failed event delivery backs off up to 256 seconds. Secrets continue to use existing environment-backed service credentials. When events are disabled no Rabbit credentials are required by transfer-service; other Compose services still use the broker. Logs contain transfer/event IDs and exception types, not tokens.

## Upgrade and tests

Old request-only transfer rows are migrated to FAILED / LEGACY_NOT_POSTED, preserving UUIDs, ownership, amounts and timestamps. They have reserved legacy keys and no retry schedule. **Upgrade never executes historical requests.** No preexisting Liquibase changeset was edited.

```sh
python3 scripts/init-env.py --upgrade
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py
python3 scripts/seed-dev-customers.py
python3 scripts/seed-dev-accounts.py
python3 scripts/smoke-transfers.py
./gradlew test :services:transfer-service:postgresTest :services:account-service:postgresTest
# Transfer unit, HTTP and transactional regression tests only:
./gradlew :services:transfer-service:test
```

The new scopes were already defined in EPIC-04's development realm; provisioning reconciles existing installations. The live smoke transfers real demo funds between two demo customers, verifies concurrent identical retries, checks account ledger/history, and tests ownership and terminal insufficient funds. Keep `.env` private.

The PostgreSQL end-to-end suite starts **two HTTP applications and two separate PostgreSQL databases**, uses real account-service postings, and injects lost responses and failed ledger writes. Its identity/token adapters use test-only cryptographic fixtures; production identity remains Keycloak. Account application classes are a test dependency only; transfer-service shares no domain entity or runtime jar with account-service. Additional tests cover HTTP security/validation, stable retries, reconciliation without tokens, concurrent submissions, migration and outbox rollback/retry. See [verification](verification.md) for actual executed checks and environment limits.
