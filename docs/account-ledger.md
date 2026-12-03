# EPIC-04 — Accounts and ledger

## Ownership and money

Account-service owns current-account balances, operations and immutable ledger entries in its own PostgreSQL database. No other service writes them. Account IDs, operation IDs and business references are UUIDs; account numbers are server-generated `MB` numbers. Self-service queries require both the validated Keycloak subject and canonical Customer ID. Foreign account IDs return 404. Customer blocking denies financial access; inactive accounts reject postings.

Only AZN is supported. Java uses `BigDecimal`; PostgreSQL uses `numeric(19,2)`. Positive amounts allow at most 17 integer digits and two fractional digits, without rounding. Account/ledger response amounts and balances are **decimal strings**, such as `"1000.00"`, preserving precision in JavaScript. Opening an account creates a zero balance. There is no public balance-mutation endpoint.

## HTTP contracts

See the [OpenAPI specification](openapi/account-service.openapi.json) and [example requests](examples/accounts.http).

| Endpoint | Authorization / behavior |
| --- | --- |
| `GET /api/v1/accounts` | CUSTOMER + `accounts:read` permission/scope; latest 100 owned accounts |
| `POST /api/v1/accounts` | CUSTOMER + `accounts:open`; zero-balance AZN account |
| `GET /api/v1/accounts/{id}` | Owned account only |
| `GET /api/v1/accounts/{id}/transactions?page=0&size=20` | Owned history, newest booking first; size 1–100 |
| `GET /internal/v1/accounts/{id}/ownership` | Card/transfer service token plus delegated customer proof; 204 when owned |
| `POST /internal/v1/account-operations/transfers` | transfer-service; `internal:accounts:transfers:post` |
| `POST /internal/v1/account-operations/transfers/expire` | transfer-service; `internal:accounts:transfers:post` |
| `POST /internal/v1/account-operations/loan-disbursements` | loan-service; `internal:accounts:loans:disburse` |
| `POST /internal/v1/account-operations/deposit-fundings` | deposit-service; `internal:accounts:deposits:fund` |
| `GET /internal/v1/account-operations/{id}` | Original service caller only; `internal:accounts:operations:read` |

Internal calls require SERVICE, the exact scope, account-service audience and allowlisted signed `azp`. New transfer/deposit authorizations and ownership checks additionally require `X-Customer-Authorization: Bearer <original customer access token>`. Exact authorized retries may omit that proof; the authorization receipt stores the validated subject and canonical Customer ID, never the bearer token. Account-service independently validates that token and the customer's role, permission, scope, eligibility and ownership. An arbitrary `customerId` is never authority; the former ownership query parameter is rejected. Missing/invalid proof returns 401; insufficient scope/role returns 403. Neither token may be logged.

Loan-service is trusted to authorize an approved loan before requesting disbursement. Its client cannot post transfers or deposit funding. This epic supplies posting contracts; transfer-service now orchestrates its posting contract with durable outcome recovery. Loan-service now orchestrates its approved disbursements; deposit-service now orchestrates deposits through durable authorizations and verified outcome receipts.

## Transaction and replay guarantees

A single PostgreSQL transaction writes the operation, balances and ledger. Transaction-level advisory locks serialize operation ID, idempotency key and business reference. Account rows are locked in stable UUID order; version-checked updates provide an additional guard. Insufficient funds, overflow, inactive accounts, insert errors and failed commit constraints roll back all changes. Remote customer checks happen before financial locks; no distributed transaction is used. A concurrent customer-status change is observed on subsequent eligibility checks, not atomically across databases.

Every posting requires `Idempotency-Key`, an operation UUID and transfer/loan/deposit reference UUID. An identical request by the same caller/actor returns the original committed result, including frozen balances, even after later operations. Changed payloads/keys/IDs return `409 IDEMPOTENCY_CONFLICT`; a second operation for the same type/reference returns `409 OPERATION_REFERENCE_CONFLICT`. Retain these identifiers across retries. After an ambiguous timeout, query the operation as its originating service. Retry `503 POSTING_RETRYABLE` with the same identifiers; never mint new ones to bypass a conflict.

PostgreSQL triggers reject ledger/operation updates or deletes. Deferred constraints reconcile balances to ledger totals and verify each operation's required legs at commit. Transfers have equal debit/credit entries. Loan credits cross the current-account subledger boundary. Each deposit funding has one current-account debit and one matching deposit liability credit within the same account-service transaction. This is a demo liability subledger, not a complete bank general ledger. Compensations require new operations in a future workflow, never editing history.

## Migrations and development funding

Liquibase adds account numbers/status/version, operations, ledger constraints and integrity triggers. Existing positive AZN balances receive explicit `MIGRATION_OPENING` credit entries. Unsupported legacy currencies or negative balances halt migration for operator remediation; balances are never silently converted.

After Compose startup and realm provisioning:

```sh
python3 scripts/seed-dev-customers.py
python3 scripts/seed-dev-accounts.py
python3 scripts/smoke-ledger.py
```

The seed script opens accounts through authenticated APIs, then invokes a local CLI inside account-service. It credits the oldest account for `demo` and `demo-other` with 1000.00 AZN once per account. Repeating initialization does not refill spent funds. The CLI requires the `dev-funding` profile, `minibank.dev-funding.enabled=true`, `MINIBANK_DEMO_MODE=true` and explicit `DEV_FUNDING_SUBJECTS`. Compose enables demo mode only locally. No funding HTTP endpoint exists; do not enable this profile in production. Credentials remain in private `.env`.

## Verification

```sh
./gradlew test :services:account-service:postgresTest :services:customer-service:postgresTest
npm test --prefix frontend/internet-banking
npm run build --prefix frontend/internet-banking
```

PostgreSQL 17 Testcontainers checks exercise concurrent opposing transfers, competing debits, concurrent duplicates, rollback/retry, frozen replay results, immutable records, deferred reconciliation, legacy opening balances, scopes and ownership attacks. The React Accounts workspace displays exact balances and server-paged history. `smoke-ledger.py` uses real Keycloak tokens against Compose; `smoke-browser.cjs` checks the history drawer and next-page request. See [verification](verification.md) for completed checks and current limits.

EPIC-05 adds the card-only `/internal/v1/accounts/{id}/card-eligibility` read contract with `internal:accounts:cards:validate`, returning the stored account owner, currency and status without caller-supplied identity. See [card ordering](card-ordering.md).

EPIC-06 adds durable transfer authorization and terminal outcomes. New operations require customer proof; exact authorized retries by transfer-service may omit it. The `/internal/v1/account-operations/transfers/{operationId}/outcome` endpoint distinguishes AUTHORIZED, POSTED and REJECTED. Only a receipt, not a transport error or 404, establishes the terminal financial result. See [internal transfers](internal-transfers.md).

EPIC-07 adds loan-only account eligibility and durable disbursement outcome receipts. `loanId` in the posting request is the approved application UUID; stable operation/key/reference replay cannot credit it twice. See [loan guide](loan-products-applications.md).

## Deposit liability

`deposit_liabilities` records the bank's principal obligation for each funded application; `deposit_liability_entries` has an immutable matching `CREDIT` entry. PostgreSQL deferred triggers require every deposit funding posting to have exactly one matching liability credit and reject edits/deletes. Older posted deposit funding operations are backfilled into the liability tables during migration without changing customer balances. The internal outcome endpoint returns the debit operation and liability credit as a caller-scoped receipt. Deposit-service validates both legs before creating an ACTIVE deposit. See [deposit opening](deposit-products-opening.md).
