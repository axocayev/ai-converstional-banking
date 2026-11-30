# Deposit Products and Opening

Deposit-service owns product definitions, applications, contractual snapshots, deposit accounts and a `DepositOpened` outbox. Account-service owns current-account balances and its deposit liability subledger. These services use separate databases. The authenticated customer subject resolves to a canonical Customer ID; clients cannot submit a Customer ID as ownership proof.

## Products and quote

`GET /api/v1/deposits/products` returns active Standard Deposit (6% annual, 100 AZN minimum, 6 months) and Premium Deposit (8% annual, 1000 AZN minimum, 12 months). The submitted term must equal the selected product term. Expected maturity uses `principal + roundHalfUp(principal × annualPercent × months / 1200, 2)`. The application saves the rate and term at submission. This is a quote, not accrued interest or a payable balance.

## Opening and recovery

Send `POST /api/v1/deposits/applications` with `productId`, `sourceAccountId`, `amount`, `termMonths`, and an `Idempotency-Key` header. The service checks that the source is an active AZN account owned by the authenticated customer and has enough available balance. That read is a preflight; account-service rechecks the balance under a row lock when it posts. An identical request with the same key reuses the application and account operation ID. A changed request returns `409 IDEMPOTENCY_CONFLICT`.

Account-service records a durable authorization before posting. In one PostgreSQL transaction it debits the current account, appends an immutable debit ledger entry, records a deposit liability, and appends its matching liability credit. It exposes a caller-scoped receipt with both legs. A lost response remains `REQUESTED`: deposit-service queries the receipt and retries authorized work with the same operation ID. New authorizations require the customer's validated delegated token; no token is stored in either database. A confirmed rejection becomes `FAILED`. A matching `POSTED` receipt makes the application `FUNDED`; deposit-service then creates an `ACTIVE` deposit and its outbox event in one local transaction. A worker resumes `REQUESTED` or `FUNDED` work after crashes.

`GET /api/v1/deposits/applications` and `GET /api/v1/deposits` return only the caller's records. `GET` by UUID returns 404 for other customers. The opening date is the UTC date of confirmed account posting; maturity is that date plus the fixed term. At maturity a worker changes the display status to `MATURED` without moving money. No early withdrawal, payout, compounding, accrual or rollover is available.

## Example

```http
GET /api/v1/deposits/products
Authorization: Bearer <customer-access-token>

POST /api/v1/deposits/applications
Authorization: Bearer <customer-access-token>
Idempotency-Key: deposit-demo-001
Content-Type: application/json

{"productId":"11111111-0000-4000-8000-000000000001","sourceAccountId":"<owned-active-account-uuid>","amount":"100.00","termMonths":6}
```

`201` means funded and activated; `202` means the receipt or activation is pending. Poll `Location`, or retry the same POST and key with a fresh customer token. Funding rejections use the standard error response and remain visible on the application. See [OpenAPI](openapi/deposit-service.json).
