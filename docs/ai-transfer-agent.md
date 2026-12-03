# AI-07: Transfer Agent and human approval

The LangGraph4j Transfer Agent collects literal transfer details and prepares a preview. A separate Java `ConfirmedTransferService` is the only AI component that can execute a transfer. Neither the classifier, graph nodes, chat text nor a model tool call can authorize it. `executeConfirmedTransfer` has no `@Tool` annotation and the AI delegation filter deliberately has no grant for the confirmation endpoint.

## Customer flow

1. Ask, for example: `Send 12.30 AZN from account-1 to <recipient account UUID or account number> reference "Lunch"`.
The equivalent Azerbaijani form is supported: `mənim account-1 hesabımdan 77 azn <recipient UUID> hesaba köçür`. The form `<recipient UUID> bu hesaba köçür` (also `o`, `həmin`, `hemin`) and ASCII spelling (`hesabimdan`, `kocur`, `gonder`) are also accepted. A missing or ineligible recipient produces a specific recipient-not-found message instead of a generic availability/access error. Explicit transfer wording takes precedence over an earlier account-balance topic; chat confirmation and negation remain blocked.

2. Alternatively, start with `I want to transfer` (or `Pul köçürmək istəyirəm`). The assistant asks one question at a time: sender account, recipient account, then amount. Reply with `account-1` or an owned account UUID/number, then the recipient UUID/number, then a number such as `77` or `77.50`. The current question, selected values and language are persisted with the conversation, so short replies continue the correct step after a refresh or service restart. Each account is validated before advancing; invalid recipients or insufficient funds preserve the other valid answers. Full transfer instructions can still supply multiple details in one message. Sender choices come from the authenticated customer's ACTIVE AZN accounts. Selection is bound to the actual account UUID across subsequent turns. Exact recipient UUIDs and bank account numbers are supported; names, phone numbers and inferred recipients are not.
3. The agent uses trusted account APIs to check source ownership, recipient existence, account status, currency and available balance. Conditional instructions, multiple amounts and attempts to bypass approval ask for clarification. The model reads the instruction, and every number and account identifier in the message must match what it extracted. A guessed value, or a second amount or account, asks for clarification instead of preparing a preview.
4. React reloads the server's actions for the conversation and renders previews and receipts as assistant messages inside the scrollable chat, above the message composer. Cards show masked sender/destination, exact decimal amount, currency, the user's note, expiry and lifecycle status. New cards follow the latest conversation content without pulling the view away when the customer scrolls up to read older messages. The backend does not authorize recipient-name disclosure, so no name is shown or inferred.
The card’s **Close** button hides it without cancelling the action; **Show closed transfer cards** restores it in the current workspace. **Check status** reconciles the selected receipt, reloads saved transfer cards and refreshes transfer history and account balances.

5. Only pressing **Confirm transfer** calls the dedicated authenticated POST endpoint with `{ "confirmed": true }`. Sending “yes”, “confirm”, or a forged model tool name in chat cannot execute anything. Unknown body fields, including identity and replacement amounts, are rejected.
6. React checks receipts using GET. Reloading a conversation recovers durable actions independently of chat history or model availability. **Resume confirmed transfer** explicitly retries the same previously confirmed action; polling never posts.

The note is immutable approval metadata. The existing transfer-service owns the financial reference (`MBT-…`), which is displayed separately as the bank reference; the note is not represented as a ledger reference.

## APIs and boundaries

All approval routes require a validated CUSTOMER bearer token, `transfers:create` permission and OAuth scope. SERVICE tokens cannot confirm. Every lookup checks both the signed subject and canonical customer-service identity. Action IDs are cryptographically random UUIDs, but possession of an ID alone gives no authority. Identity, credentials, recipient names, URLs and financial keys are never model arguments.

| Method and route | Behavior |
| --- | --- |
| `GET /api/v1/ai/sessions/{id}/transfers` | Owned saved previews and receipts |
| `GET /api/v1/ai/transfers/{id}` | Read and reconcile bank receipt; never moves funds |
| `POST /api/v1/ai/transfers/{id}/confirm` | Explicit confirmation body; validate, claim, execute exact stored intent |
| `POST /api/v1/ai/transfers/{id}/cancel` | Cancel PREPARED; idempotently return CANCELLED/EXPIRED; 409 after confirmation |

Confirmation returns 200 for PREPARED/terminal projections and 202 for PROCESSING/UNKNOWN. A receipt contains actual transfer and operation IDs only after the authoritative bank response is known. FAILED means a durable transfer-service rejection, never an inferred timeout failure. A cancelled/expired confirmation returns that terminal state without posting.

The preparation capabilities are `getEligibleSourceAccounts`, `resolveRecipientAccount`, `validateTransfer`, and `prepareTransfer`. They have no executor reference. The request-bound preparation callback is invoked inside the graph's TRANSFER branch; it receives authenticated server context outside serialized graph state. The existing model read whitelist remains unchanged. Generic `FinancialOperationTools` remain disabled, including loan and deposit mutations.

Trusted banking endpoints added here:

- `POST /api/v1/accounts/transfer-preview/recipient`: exact identifier to minimal account UUID, AZN currency and masked account number. Uses `ai:transfers:preview` plus independently verified delegated customer proof.
- `GET /api/v1/transfers/by-idempotency-key?key=…`: recover the owned transfer after a lost POST response.
- `GET /api/v1/transfers/operations/{operationId}`: reconcile the known owned operation. Both reads use the existing `ai:transfers:create` service scope and customer proof; they never initiate a posting.

## Persistence, claims and recovery

Liquibase appends changesets 006/007 to the orchestrator's PostgreSQL schema. `PendingTransfer` binds subject, canonical customer, source/destination, exact amount, AZN, note, stable `ai-transfer:{actionId}` key and a five-minute expiry. A PostgreSQL trigger rejects payload, key, identity or expiry changes and terminal-state reversal. Transfer/operation IDs are unique and cannot be replaced once bound. Confirmation, preparation, supersession and outcome transitions have an audit record without tokens or prompts.

Preparation locks the owned conversation row and deduplicates the canonical payload within that conversation. Editing the payload cancels older unconfirmed previews. Repeating the identical intent returns the original action, including a completed or failed one; use a new conversation for another identical payment. A cancelled or expired action can never move funds, so repeating it prepares a new preview that needs its own confirmation.

```mermaid
stateDiagram-v2
    [*] --> PREPARED: trusted prepare
    PREPARED --> CANCELLED: cancel or edited preview
    PREPARED --> EXPIRED: five minute deadline
    PREPARED --> PROCESSING: authenticated confirm / atomic claim
    PROCESSING --> UNKNOWN: response unavailable
    UNKNOWN --> PROCESSING: resume same action and key
    PROCESSING --> COMPLETED: matching bank receipt
    UNKNOWN --> COMPLETED: matching bank receipt
    PROCESSING --> FAILED: durable bank rejection
    UNKNOWN --> FAILED: durable bank rejection
```

Before an initial claim, confirmation re-resolves identity and rechecks source ownership, destination, available balance and policy. An atomic conditional update claims PREPARED only before expiry, or leases previously confirmed work for recovery. There is no network call inside the database transaction. The claim commits before posting. Concurrent requests cannot own the same active 60-second lease. Cancellation and expiry can affect only PREPARED, and race safely against that update.

Every attempt calls the existing idempotent transfer-service with the same immutable payload and key. Its database uniqueness, stable operation ID and account-service's durable posting receipts protect funds even if a process dies, the lease expires while a slow call is running, or an HTTP response is lost. A failed local receipt write leaves recoverable confirmed work. No caller can substitute an amount, account or fresh key at confirmation.

A missing/unavailable receipt preserves PROCESSING/UNKNOWN. Once known, reconciliation checks the operation ID, transfer ID, canonical customer, idempotency key, accounts, amount and currency against the intent. Initial response loss uses the stable key to discover the bank-generated operation ID; subsequent reads use that operation ID. A pending bank receipt does not prove money has not moved. A resumption revalidates before posting; a validation failure preserves the existing processing action rather than inventing a financial failure.

Recovery does not persist bearer tokens: authenticated status reads reconcile, and an explicit resume can reclaim an abandoned lease. Transfer-service's existing worker independently reconciles already authorized account postings. An action interrupted before transfer-service accepts it needs the customer to resume after the lease; it is not silently executed by a token-free AI worker. Expiry applies to unconfirmed previews; it does not revoke an accepted confirmation or cancel an uncertain financial operation.

## Configuration and verification

`AI_BANKING_TOOLS_ENABLED=true` enables preparation and approval APIs. `AI_BANK_MUTATIONS_ENABLED` must remain false: it controls generic mutation tools, not the dedicated AI-07 confirmation service. Existing AI service scopes suffice; deploy account-service, transfer-service, shared security libraries and orchestrator together. No previous migration is edited.

No existing bank step-up rule was present. To apply a bank-approved policy, configure `AI_TRANSFER_STEP_UP_AMOUNT` to a positive AZN threshold and `AI_TRANSFER_REQUIRED_ACR` to the trusted identity provider's required ACR. A signed token at/above the threshold must have that exact ACR and an `auth_time` within five minutes. A missing/mismatched/stale value returns `ADDITIONAL_AUTHENTICATION_REQUIRED` before claim or execution. Chat text/client flags cannot satisfy it. Defaults (`0`, empty ACR) introduce no invented monetary threshold. The UI directs the customer to complete bank authentication; the identity provider must supply the configured ACR/authentication flow.

```sh
./gradlew :services:ai-orchestrator-service:test :libs:ai-banking-tools:test :libs:service-foundation:test :libs:security-core:test :services:account-service:test :services:transfer-service:test
./gradlew :services:ai-orchestrator-service:postgresTest # PostgreSQL 17 Testcontainers; Docker required
cd frontend/internet-banking
npm test
npm run build
```

Regression scenarios cover real LangGraph collection/draft persistence, spoofed chat/API confirmations, cross-user and service-token denial, unknown request fields, revalidation, duplicate clicks, concurrent prepare/confirm, abandoned leases, repeated uncertain retries, lost responses, operation-ID reconciliation, mismatched receipts, cancelled/expired previews, durable rejection and bank step-up claims. The PostgreSQL suite reuses these scenarios and additionally checks trigger-protected immutability. No live banking or model service is needed by these regression tests.

## Validation in this workspace

The implementation was compiled with Java 21. Direct JUnit execution against the cached dependencies passed the orchestrator/approval, banking-tool and security regression suites (66 tests), the account HTTP suite (8 tests) and transfer HTTP suite (5 tests). The H2 run intentionally skips the PostgreSQL-only trigger assertion. React's 22 tests, TypeScript production build and ESLint checks passed. Gradle cannot start its lock socket in this sandbox, and Docker is inaccessible, so the PostgreSQL task and socket-dependent HTTP model/identity integration tests were not run here. Run the documented Gradle tasks in the normal development environment before deployment. The OpenAPI files parse as JSON; the local Swagger validator dependency is unavailable here.

The browser regression `frontend/internet-banking/e2e/ai-chat.spec.ts` checks that transfer controls stay inside the chat, dismissal/restoration works, status checks refresh transfer history and balances, and cancelled actions restore after reload. It blocks financial posting/confirmation requests and only prepares and cancels a synthetic demo action. Run it against the seeded stack with private `E2E_CUSTOMER_PASSWORD` configuration using `npm --prefix frontend/internet-banking run test:e2e -- ai-chat.spec.ts`.

## Read-only transfer history

Customers can ask `sonuncu 5 transferi göstər` or `show my last 5 transfers` in chat. This bypasses transfer preparation and reads the authenticated customer’s actual transfer history. Default five, maximum twenty; non-integer or conflicting limits ask for clarification. Replies show authoritative amounts, statuses, timestamps and bank references with masked destination account ID suffixes. A history request pauses the current entry question without executing or changing any saved approval action.

Transfer-history validation: containerized Gradle ran the complete `ai-banking-tools` and orchestrator test tasks, plus `AiDelegationFilterTest` and transfer-service `TransferSmokeTest`: 104 passed, one PostgreSQL-only trigger assertion skipped under H2, no failures. Coverage includes the exact Azerbaijani prompt, integer limits, graph bypass of preparation/execution, masked authoritative responses, HTTP delegation and customer isolation. This run does not establish PostgreSQL locking/trigger behavior.

Redeployed transfer-service and ai-orchestrator-service successfully; both became healthy. Authenticated live read-only checks passed for the exact Azerbaijani prompt, English/ASCII variants and excessive-count rejection. Responses matched existing bank history and masked destination IDs. Transfer records and account snapshots were unchanged before/after; no confirmation or financial posting was performed.
