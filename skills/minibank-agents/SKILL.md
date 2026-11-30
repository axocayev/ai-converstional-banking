---
name: minibank-agents
description: Implement and troubleshoot MiniBank banking agents, trusted API tools, and human-approved transfers in this repository. Use for LangGraph4j routing, English/Azerbaijani intent extraction, approval UI, transfer recovery, and related deployment checks.
---

# MiniBank banking agents

Use this skill when changing the repository's conversational banking flows. These are coding-agent instructions, not runtime model instructions or authorization to move funds.

## Find the owning code

Read [repository setup](../../README.md) and [project instructions](../../docs/agent-instructions.md) for architecture and current commands. Root `AGENTS.md` contains historical empty-project guidance; inspect the actual manifests and source. Preserve the existing instructions file.

- Conversation routing, extraction and persisted drafts: `services/ai-orchestrator-service/src/main/java/com/minibank/ai/orchestrator/graph/`.
- Preparation, immutable actions, claims and confirmation APIs: the adjacent `transfer/` package.
- Fixed banking HTTP clients, delegated identity and model tool whitelist: `libs/ai-banking-tools`.
- Route policy and independently verified service/customer delegation: `libs/security-core` and `libs/service-foundation`.
- Authoritative account validation and financial execution: `services/account-service` and `services/transfer-service`.
- Approval cards and cache refresh: `frontend/internet-banking/src/TransferApprovalPanel.tsx`.

For transfers, read [AI-07 approval and recovery](../../docs/ai-transfer-agent.md) and [transfer-service contracts](../../docs/internal-transfers.md). For other tools, read [banking tool boundaries](../../docs/ai-banking-tools.md); for graph changes, read [orchestration](../../docs/ai-orchestration.md). Follow the relevant implementation when older architectural examples differ.

## Preserve the approval boundary

- LangGraph4j may collect details and prepare an action. `ConfirmedTransferService` executes only through the dedicated authenticated confirmation endpoint. Never register execution or confirmation as a model tool; chat text, model output and action-ID possession are not approval.
- Derive subject and canonical customer identity from validated authentication. Require the customer role, permission and OAuth scope. Downstream APIs must independently enforce ownership and delegated service authority.
- Persist immutable source, destination, exact BigDecimal amount, AZN currency, note, owner, key and expiry. Atomically claim before calling the bank. Keep the payload and idempotency key unchanged across retries, duplicate clicks, expired leases and lost responses.
- Only authoritative matching bank receipts establish COMPLETED or FAILED. Preserve PROCESSING/UNKNOWN when uncertain. Discover a missing receipt by the stored key, then reconcile using its operation ID. Never retry with a new key to escape an uncertain result.
- Cancellation and expiry affect unconfirmed actions only. Preserve configured bank step-up checks; a client flag or model instruction cannot satisfy additional authentication.
- Resolve recipients through trusted APIs. Display masked destinations and disclose a recipient name only when the backend explicitly supports and authorizes it. Never infer a customer name from a message or account identifier.
- Account-service alone changes balances. Keep applied Liquibase changesets immutable and append migrations in the owning service. Sharing PostgreSQL does not authorize cross-service table access.

## Handle language and errors precisely

Extract literal values without guessing missing accounts, amounts or recipients. Ask for clarification for missing, conflicting, negated or conditional instructions. Keep English, accented Azerbaijani and ASCII Azerbaijani regression coverage when changing parsing.

Useful regression forms, using synthetic account fixtures:

- `Send 77 AZN from account-1 to <recipient UUID>`.
- `mənim account-1 hesabımdan 77 azn <recipient UUID> hesaba köçür`.
- `mənim account-1 hesabımdan 88 azn <recipient UUID> bu hesaba köçür`.
- `hesabimdan`, `kocur`, `gonder`, and modifiers `bu`, `o`, `həmin`, `hemin`.

Use Unicode-aware boundaries for Azerbaijani. Modifiers and currency words are not account identifiers. Do not silently inherit old recipient/amount fields for an explicit new transfer. Chat instructions such as “confirm”, “təsdiq et” or “köçürmə” must never initiate execution.

Distinguish not-found, denied, invalid and unavailable responses. A recipient `404` should ask the customer to check the recipient identifier, not imply a bank outage. Trace the correlation ID and failing API stage without logging tokens, prompts or full banking payloads. Do not weaken authorization to make a failing request succeed.

## Preserve UI semantics

Render previews and receipts from server-owned actions. Poll status through read-only APIs. Confirmation must be an explicit button action; network retries must reuse the same saved action.

Closing a card only hides it; cancellation is a separate operation. Status checks reload saved actions and refresh the transfer history/detail and account-balance query caches. Preserve dismissed cards across polling and conversation updates, with a way to restore them. After an unconfirmed HTTP response, do not leave the UI claiming that no funds moved.

## Verify the changed behavior

Run relevant checks from the repository root; choose the affected modules rather than treating this list as mandatory for every edit:

```sh
./gradlew :services:ai-orchestrator-service:test :libs:ai-banking-tools:test
./gradlew :libs:security-core:test :libs:service-foundation:test
./gradlew :services:account-service:test :services:transfer-service:test
./gradlew :services:ai-orchestrator-service:postgresTest
npm --prefix frontend/internet-banking test
npm --prefix frontend/internet-banking run build
npm --prefix frontend/internet-banking run lint
```

Use PostgreSQL tests for claims, locking and database triggers; H2 alone does not verify these. For financial/security changes, cover the relevant denial, replay, concurrency, interrupted-workflow and uncertain-outcome cases. Do not confirm a transfer in the running demo merely to validate deployment. Prefer isolated synthetic integration tests, read-only live checks, or a prepare-and-cancel check when appropriate.

If tooling is blocked, record the actual limitation and any alternative checks performed. Compilation, skipped tests, image builds, service readiness and end-to-end execution are different evidence.

## Deploy when authorized

Use existing session authorization for deployment; this skill does not grant deployment permission. Inspect `docker compose --profile ai ps` and the changed dependencies first. Rebuild consumers when shared libraries change. For isolated frontend or orchestrator changes:

```sh
docker compose up --build -d --no-deps --wait --wait-timeout 120 frontend
docker compose --profile ai up --build -d --no-deps --wait --wait-timeout 180 ai-orchestrator-service
```

Preserve volumes, customer subjects, existing secrets and balances. Do not reseed, reset data, or replace identity state to resolve a startup failure. Check actual readiness and any new migration after startup. A healthy banking stack does not prove model readiness: the AI services use the configured Ollama endpoint, which may be a host process. Report blocked dependencies instead of disabling readiness or claiming deployment is fully healthy.

Finish with what changed, checks actually run, material limits, and whether the running services were redeployed. Keep credentials and customer financial data out of committed files and output.
