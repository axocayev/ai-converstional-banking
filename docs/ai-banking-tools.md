# AI-03 secure banking tools

The `ai-banking-tools` Java module implements AccountTools, TransferTools, LoanTools, DepositTools, CustomerContextResolver, BankingApiClient/RestBankingApiClient, ToolAuthorizationPolicy and BankingToolsFactory. It uses existing REST APIs; it contains no JDBC client, SQL tool, core-bank entity or dynamic model-selected URL.

## Verifiable delegation contract

AI service calls go directly to fixed configured service origins. `Authorization` carries a Keycloak client-credentials token for the allowlisted `ai-orchestrator-service`, with the target service audience and exactly the requested `ai:*` scope. `X-Customer-Authorization` carries the original signed customer access token. This is the platform's existing dual-token delegation pattern, not an unsigned customer-ID header or a homemade JWT.

The target's shared Spring Security filter validates the service JWT through its resource server first. It checks the exact route/method, service name, audience, caller and scope, independently decodes the delegated JWT with the configured Keycloak signature/issuer/audience/expiry validator, and requires CUSTOMER plus the matching permission and OAuth scope. It then invokes the existing controller/service as that authenticated customer. Those services resolve canonical ownership and eligibility again. The original service authentication is restored after the request. Gateway does not accept service tokens for public customer routes; the delegated client calls the services directly.

No customerId, userId, role, permission or scope is a model tool argument. CustomerContextResolver resolves the validated subject through delegated `/api/v1/me`, checks the returned subject, and binds a non-null canonical customer ID. Credentials live only in an ephemeral server-side context, are redacted from stringification, and never enter graph state or model prompts. Staff tokens cannot be used as customer banking contexts.

| Tool method | Service scope | Customer permission | Output |
| --- | --- | --- | --- |
| accountBalances | ai:accounts:read | accounts:read | Up to 20 account UUIDs, currency, balance, status |
| accountTransactions | ai:accounts:read | accounts:read | Direction, amount, currency and time; bounded paging |
| loanDetails | ai:loans:read | loans:apply | Principal, remaining principal, rate, status |
| depositDetails | ai:deposits:read | deposits:open | Principal, rate, maturity, expected balance, status |
| transferPreview | ai:transfers:preview | transfers:create | Advisory amount, account UUIDs and funds availability |
| getRecentTransfers | ai:transfers:create | transfers:create | Latest owned transfers: amount, currency, bank status, time, reference and masked account ID suffixes |

The runtime catalog checks an exact whitelist of supported annotated read methods. Account numbers, customer IDs/contact details, ledger descriptions and credentials are omitted. Responses are typed Result values with OK, DENIED, INVALID, NOT_FOUND, UNAVAILABLE or UNCERTAIN status and sanitized codes. No prompt or model output changes policy or turns a denial into an approval.

## Read and mutation separation

FinancialOperationTools provides server-only createTransfer/applyLoan/openDeposit methods with typed inputs and mandatory stable Idempotency-Key values. It has no `@Tool` annotations and is never included in the model catalog. AI_BANK_MUTATIONS_ENABLED must remain false in the orchestrator; enabling it fails startup. [AI-07](ai-transfer-agent.md) implements transfer approval through a separate authenticated Java service, with immutable stored parameters, atomic claims and the same key after an uncertain outcome. Generic mutation helpers never become model tools.

The graph binds read tools outside serializable state for each authenticated request. ACCOUNT, LOAN and DEPOSIT nodes can now execute fixed minimal read operations. Tool results go directly to the deterministic response node, not back to an LLM for reinterpretation. A DENIED result terminates handoffs and produces an authoritative denial response. TRANSFER preview is available through the explicit tool catalog but is not inferred/executed from arbitrary free text. Other mock/retrieval boundaries remain explicit.

## Documented banking contract addition

Account-service adds authenticated `POST /api/v1/accounts/transfer-preview`. Body: sourceAccountId, destinationAccountId, amount and AZN currency. It rechecks source ownership, distinct active accounts, precision and supported currency, returns only an advisory result, and never posts funds or reserves a balance. Destination customer details/balances are never returned. The actual transfer service remains authoritative and revalidates final eligibility/funds in its normal posting workflow. The shared delegation filter is the other additive integration contract; existing banking ownership and posting code is retained.

## HTTP behavior and configuration

URLs, OAuth scopes, audiences, paths and methods come from server configuration/enum allowlists. Account IDs are UUIDs and page sizes are capped at 20. Redirect following is disabled so a response cannot redirect credentials elsewhere. Reads and read-only previews retry at most once for connection errors or 5xx; 401/403/404 are not retried. Mutation requests are not automatically retried even though their APIs are idempotent. Connection loss or 5xx after a mutation is UNCERTAIN, never a claim that the operation failed. Retry/query with the same key through the authoritative service workflow.

Use AI_BANK_HTTP_CONNECT_SECONDS (default 3) and AI_BANK_HTTP_READ_SECONDS (default 8), each 1–30. Correlation IDs propagate in X-Correlation-ID. Raw response errors, tokens, passwords, prompts and full tool results are not logged. OAuth2AuthorizedClientManager caches and refreshes scoped service tokens in memory.

## Local setup

```sh
python3 scripts/init-env.py --upgrade
# Rebuild target services because they must validate the new delegation contract:
docker compose --profile ai build customer-service account-service transfer-service loan-service deposit-service api-gateway ai-orchestrator-service
python3 scripts/provision-dev-realm.py
# With enough Docker RAM for the AI profile and banking stack:
docker compose --profile ai up -d
```

`AI_TOOLS_CLIENT_SECRET` is private server configuration, passed to Keycloak and orchestrator only. Realm provisioning adds a SERVICE account and audience-specific optional scopes without granting admin roles. Set AI_BANKING_TOOLS_ENABLED=true to bind live read tools; false retains the AI-02 mock-only path for isolated graph testing. Existing realm/client changes require the provisioning script, not just a Keycloak restart. Do not remove identity/database volumes to upgrade.

## Verification

Run `python3 scripts/smoke-ai-tools.py` against the running stack for a read-only live delegation check. It uses private local development credentials, checks cross-customer denial and confirms preview leaves balances unchanged. Set `KEYCLOAK_URL` and the `*_SERVICE_URL` environment variables when running inside the Compose network.

The containerized runner in `infra/docker/ai-test.Dockerfile` includes shared delegation tests, fake API authorization tests, real HTTP/OAuth protocol tests, target-account Spring ownership/preview tests, graph-denial tests and the existing AI/security tests. It checks independent JWT signatures/issuer/audience/expiry through the test decoder, scoped delegation, context restoration, input/route restrictions, output minimization, read-only retry limits, redirect rejection, idempotency header preservation and uncertain mutations. Real Keycloak/production-like PostgreSQL checks must be reported separately from mocks/H2 and protocol fixtures. See `docs/verification.md` for results actually executed.

## Transfer history in chat

`sonuncu 5 transferi göstər`, `son 5 kocurmeni goster` and `show my last 5 transfers` use a separate read-only graph branch. The default count is five; explicit counts must be integers from 1 to 20. The fixed `GET /api/v1/transfers` banking API independently enforces customer ownership through dual-token delegation. Results are sorted newest first and limited before returning to chat. Account UUIDs are reduced to masked suffixes; these are labeled account IDs, not account numbers. No recipient name is inferred.

History requests bypass payment preparation and pause a pending conversational question, preserving the draft fields. They never confirm, cancel or execute a payment. Empty history, denied access and unavailable services have distinct responses; failures never produce invented transfers.

## Transaction sums

`AccountTools.sumTransactions(accountId, direction, period, fromDate, toDate, timeZone, limit)`
is registered in the shared read tool whitelist. Directions: `CREDIT`, `DEBIT`, `BOTH`.
Periods: `DAILY`, `WEEKLY`, `MONTHLY`, `TOTAL`; these control grouping within the requested range.
Dates are inclusive ISO calendar dates in the explicit IANA timezone. Weeks start Monday;
weekly/monthly bucket labels are calendar period starts and may precede the range start.
Use `limit=0` for all matches or `1..20` for the latest matching transactions after filtering.
For example: `sumTransactions(accountId, "BOTH", "DAILY", "2026-11-01", "2026-11-11", "Asia/Baku", 0)`.
For the last five transactions use `TOTAL`, an explicit date range, and `limit=5`.

The tool uses BigDecimal, groups currencies separately, and returns positive credit/debit sums,
credit-minus-debit net, counts, totals, and nonempty period buckets. Empty results include a zero
account-currency total. Ownership and permissions use the existing delegated account API.
The scan is bounded at 20,000 rows and fails without a partial result on exhaustion, page failures,
or detected ledger changes. Offset pagination cannot guarantee a snapshot under concurrent postings;
a database snapshot aggregation endpoint is needed for that guarantee. The deterministic chat account router invokes this tool for standalone English requests such as
`sum of last 5 transaction` and `total of last 5 transactions`, bypassing document retrieval.
Date grouping and direction filters remain available through the callable tool interface.
No standalone MCP transport is configured in this repository.

Validation: `./gradlew :libs:ai-banking-tools:test`.

Live validation: `python3 scripts/smoke-ai-transaction-sums.py` (running local Compose stack and demo credentials in `.env`).

For a new sum request with multiple accounts and no account reference, chat asks which account,
even when a prior turn selected one. Reply `account-2`, or ask directly for
`sum of last 5 transactions for account number 2`. Explicit unknown references prompt selection
rather than falling back to an earlier account. Follow-ups such as `what about my other account?`
retain the sum operation while switching accounts.
