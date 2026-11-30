# EPIC-07 — Loan products and applications

## Products, quote and customer ownership

Loan-service owns `loan_products`, `loan_applications`, disbursed `loans`, and immutable `loan_decision_audit`. Customer/account IDs are UUID references, never cross-service foreign keys. The application uses the canonical customer ID resolved from its validated Keycloak subject and rejects inactive/blocked customers. Request DTOs accept product, receiving-account, amount and term only; clients cannot set owner, rate, installment or decision.

Liquibase seeds two AZN products:

| Product | Annual interest | Amount | Term |
| --- | --- | --- | --- |
| Personal Loan | 12.0000% | 100.00–100000.00 AZN | 6–60 months |
| Express Loan | 18.0000% | 50.00–5000.00 AZN | 3–24 months |

Applications require an active product and a positive amount/term within its bounds. Money supports 17 integer digits and at most two decimal places without rounding the requested principal. Account-service's scoped `GET /internal/v1/accounts/{id}/loan-eligibility` derives the persisted owner, canonical customer, currency and status. Only `loan-service` with SERVICE, account-service audience and `internal:accounts:loans:validate` can call it. Loan-service compares that owner to its trusted applicant and requires ACTIVE/AZN; a submitted customer ID is never proof of ownership.

The estimated installment uses end-of-month ordinary-annuity payments:

`r = annualInterestRate / 1200`, `payment = principal × r × (1+r)^months / ((1+r)^months − 1)`.

At zero interest, payment is principal/months. Intermediate arithmetic uses `BigDecimal` with DECIMAL128; the final AZN payment uses scale 2 and HALF_UP. A payment exceeding supported money precision is rejected explicitly. For example, 1000.00 AZN at 12.0000% for 12 months estimates **88.85 AZN/month**. The [OpenStax loan-amortization reference](https://openstax.org/books/principles-finance/pages/8-3-loan-amortization) explains using a monthly rate and monthly payment periods. These are nominal annual interest percentages, not a fee-inclusive APR. Repayment scheduling/final-payment adjustments and interest accrual are outside this MVP.

The annual rate and calculated installment are frozen at submission. Later product-rate changes do not reprice the application or resulting loan. Product availability is checked again before the first approval; an already approved application keeps its recorded decision and quote.

## API and pagination

See [OpenAPI](openapi/loan-service.openapi.json) and [requests](examples/loans.http).

| Endpoint | Access / behavior |
| --- | --- |
| `GET /api/v1/loans/products` | CUSTOMER + `loans:apply`; active catalogue |
| `POST /api/v1/loans/applications` | Same; body productId/disbursementAccountId/amount/termMonths; requires Idempotency-Key |
| `GET /api/v1/loans/applications` | Own application history, newest first |
| `GET /api/v1/loans/applications/{id}` | Own application and disbursement state |
| `GET /api/v1/loans` / `GET /api/v1/loans/{id}` | Own disbursed loans, principal balance and ACTIVE status |
| `GET /api/v1/loans/applications/review` | Authorized staff; oldest first; status filter defaults to SUBMITTED |
| `GET /api/v1/loans/applications/{id}/review` | Authorized staff detail |
| `POST /api/v1/loans/applications/{id}/approve` | BANK_OPERATOR or ADMIN + `loans:approve` |
| `POST /api/v1/loans/applications/{id}/reject` | Same; nonblank reason up to 250 characters |
| `GET /api/v1/loans/applications/{id}/audit` | Own history, or authorized staff |

Every permission requires its client authority and OAuth scope. BANK_OPERATOR with `applications:review` may review without deciding. BANK_OPERATOR/ADMIN with `loans:approve` can review and decide without an additional review scope. ADMIN receives no customer ownership rights. Unscoped or wrong-role decisions return 403; missing/invalid JWT returns 401. Foreign resources/accounts return 404.

All collections return `{items,page,size,totalElements,totalPages}`. Pages are zero-based; size defaults to 20 and is limited to 1–100. Unsupported offsets return 400. Creation timestamps and UUIDs provide stable ordering; catalogue ordering is name/UUID. Money and rates serialize as decimal strings. POST submission returns 201 + Location; the same subject/key and identical request returns the existing application at its current state. Changed requests with that key return 409. A new key intentionally creates another application.

The customer Loans screen offers the catalogue, application form, paged application history and principal balances. Operator/admin workspaces provide paged status queues, simulated approval and reasoned rejection. Approval has no real credit scoring. Browser tokens stay in memory, and a submission retry retains its idempotency key.

## Durable decisions and disbursement

Application states are SUBMITTED → APPROVED → DISBURSED, or SUBMITTED → REJECTED. Approval/rejection serialize with a database row lock and version. Identical approval/rejection replays do not create new decisions. Rejected applications cannot be approved; approved applications cannot be rejected or canceled while funds may be in flight.

Approval revalidates active customer, product availability and owned ACTIVE/AZN receiving account before committing APPROVED and its audit entry. No remote call holds the application decision lock. Subsequent work uses the immutable stored account, principal, application UUID, operation UUID and posting key `loan:{applicationId}`. The account API's historical `loanId` field carries the **approved application UUID**, not the later loan-record UUID.

Loan-service calls only the scoped account posting API (`internal:accounts:loans:disburse`) using client credentials. It never connects to the account database or updates a balance directly. Account-service trusts this client to authorize approved loan credits; it independently resolves the actual account owner and checks active customer/account/currency and balance limits. It stores an immutable authorization and terminal POSTED/REJECTED outcome; the ledger credit, account balance and POSTED receipt commit in one PostgreSQL transaction. It prevents duplicate operation IDs, keys and application references.

`GET /internal/v1/account-operations/loan-disbursements/{operationId}/outcome` accepts only loan-service with `internal:accounts:operations:read` and account-service audience. A timeout, 4xx/5xx or missing receipt never proves that a credit did not happen. Loan-service completes only from a matching POSTED receipt with the expected application/operation and one exact CREDIT leg. A confirmed REJECTED receipt is terminal even if an account later becomes active again.

A 60-second database lease fences concurrent workers. Background reconciliation queries/retries the same operation and key without retaining customer or operator tokens. Approved-but-never-posted work can resume after restart using the durable local decision and scoped client credentials. Lost responses after commit recover from the account receipt without another credit. Eligibility checks are remote preconditions rather than distributed locks; a customer-status change is observed on subsequent checks, not atomically across both databases.

Disbursement tracking is separate from the decision: NOT_STARTED, PENDING, COMPLETED or FAILED. Unknown outcomes remain APPROVED/PENDING and return 202. A confirmed posting rejection retains APPROVED with disbursement FAILED and a failure code; the approval API returns standard ApiError/409 + a staff-review Location. It does not fabricate a REJECTED decision or automatically move to a different account/new operation. An ineligible customer/account before the first approval leaves SUBMITTED unchanged.

Only confirmed credit creates a Loan, with principal and remainingPrincipal equal to the approved amount and the original rate snapshot. Loan creation, DISBURSED status and the disbursement audit entry commit together locally. A local persistence failure leaves APPROVED/PENDING and safely recovers from the same receipt. No repayment, accrual or balance-editing API exists. RabbitMQ is not used for the credit or its reconciliation.

Audit actions SUBMITTED, APPROVED, REJECTED, DISBURSED and DISBURSEMENT_FAILED retain immutable actor subjects, reason and time. PostgreSQL rejects audit edits/deletes, application quote/decision tampering and changes to this MVP's disbursed loan balances. Deferred constraints reconcile the disbursed application with its loan record.

## Setup, upgrade and tests

```sh
python3 scripts/init-env.py --upgrade
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py
python3 scripts/seed-dev-customers.py
python3 scripts/smoke-loans.py
./gradlew test :services:loan-service:postgresTest :services:account-service:postgresTest
npm test --prefix frontend/internet-banking
npm run build --prefix frontend/internet-banking
```

Realm reconciliation adds `loans:approve` to the development ADMIN role/scope mapping and gives loan-service only the new loan-eligibility scope. Sign out/in to refresh existing tokens. Existing secrets remain environment-backed and private; there are no new passwords. `LOAN_RECONCILIATION_ENABLED` defaults to true and `LOAN_RECONCILE_DELAY_MS` to 5000; retry backoff reaches 160 seconds. HTTP connect/read timeouts are 3/20 seconds. The standalone Boot entrypoint is `LoanServiceApplication`.

The previous request-only `loans` table is archived as `legacy_loan_requests`, including old status/UUID/ownership. It lacks a product, receiving account and rate quote, so no genuine application/loan is fabricated and **upgrade never disburses it**, even if its old status was APPROVED. Earlier changesets are unchanged. Old POST `/api/v1/loans`, `/loans/review` and `/loans/{id}/approve` are retired; migrate clients to the application routes. GET `/loans` now returns a page of actual disbursed loan records.

Tests cover annuity examples/rounding/limits, product seeds and legacy archival, ownership/active-customer guards, scoped operator/admin decisions, frozen quotes, duplicate/concurrent approval, lost responses, restart-style reconciliation, terminal rejection, and atomic loan/audit completion. The PostgreSQL suite boots two real HTTP applications and separate databases, injecting post-commit response loss and ledger-write rollback. See [verification](verification.md) for completed checks and environment limitations.
