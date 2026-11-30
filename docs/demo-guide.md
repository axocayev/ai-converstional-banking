# Reproducible local demonstration

This is synthetic local demo software. Do not use it for real funds, real card issuance, real credit decisions, customer PII, or public production hosting. Keycloak development mode and HTTP are local conveniences. Audit, operational monitoring, resilience and event delivery still require production engineering and verification.

## Prepare

Use Docker Compose v2, about 8 GB available memory, Python 3, Java 21 for host Gradle, and Node 22 for host frontend commands. On a fresh checkout:

```sh
python3 scripts/init-env.py
# Existing checkout: python3 scripts/init-env.py --upgrade
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py
python3 scripts/seed-dev-customers.py
python3 scripts/seed-dev-accounts.py
```

Open `http://localhost:3000`. The two active customers are `demo` and `demo-other`, the operator is `operator`, and the admin is `demo-admin`. Read their generated passwords only from private `.env`. A third blocked customer is retained for negative authorization scenarios. On clean data each active customer gets two AZN accounts with balances 750.00 and 250.00. Seeding again does not restore spent balances. Catalog migrations create Standard/Premium Debit, Personal/Express Loan, and Standard/Premium Deposit.

## Walk through

1. Sign in as `demo`; check both account balances and open ledger history.
2. In Transfers, choose the first account, copy the second account UUID from account details/API, enter 10.00 AZN, review and confirm. Check the completed result and both ledger histories.
3. Order Standard Debit linked to an active account. The order starts REQUESTED.
4. Apply for a Personal Loan using an amount and term inside the displayed limits and choose a receiving account.
5. In a separate browser session sign in as `operator`. Search the customer, view the read-only summary, approve the loan after confirmation, and approve the card order. Refresh the customer session to see disbursement and the issued synthetic card; activate it.
6. Open Standard Deposit using a funded account and at least the catalog minimum. Wait for confirmed funding before expecting ACTIVE status.
7. Review balances, transfer history, loan balance and deposit maturity estimate. Compare ledger credits/debits to the operations performed.

Operator scope is assigned by the seed script. Existing sessions must sign in again after scope/role changes. Loan approvals and pending transfers/deposits can remain pending while services are unavailable; restore dependencies and allow reconciliation to finish before retrying with the original key.

## Verify and reset

Run `./gradlew build` and `./gradlew postgresTest` (Docker required). In `frontend/internet-banking`, run `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, and `npm run build`. Install Chromium with `npx playwright install chromium`; set `E2E_CUSTOMER_PASSWORD`, `E2E_OPERATOR_PASSWORD`, and `E2E_ADMIN_PASSWORD` from private local configuration, then run `npm run test:e2e`. Browser smoke tests inspect customer/staff workflows; financial integration coverage is in the backend and `scripts/smoke-*.py` scripts. These scripts create synthetic records and alter balances.

To intentionally delete all MiniBank Compose data and recreate fresh seeds:

```sh
python3 scripts/reset-demo.py --confirm-delete-minibank-data
```

This removes the `minibank` project's named volumes, including Keycloak identities. It preserves `.env`. Never run it against data you need. Without the confirmation flag it exits before touching Docker.

Known gaps: full repayment, interest accrual, early deposit withdrawal, real credit scoring and real card processing are outside MVP. EPIC-11 event/audit observability work is incomplete and its outage/restart checks have not passed. Consult `docs/verification.md` for actual executed checks.
