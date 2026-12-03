# Document-answer verification and feedback

The document branch has an explicit retrieve/select/verify loop. The chat model selects a passage; deterministic checks verify it. Document text is sent to the configured chat model but never to financial tools.

```mermaid
flowchart LR
    A[Authenticated question] --> B[Retrieve 10 authorized snippets]
    B --> C[Select complete passage]
    C --> D[Verify source and citation]
    D -->|Pass| E[Answer with source citation]
    D -->|Incomplete evidence, first attempt| F[Refine query; retrieve up to 20]
    F --> C
    D -->|Still insufficient or ambiguous| G[Ask for clarification]
    E --> H[Helpful or Not helpful]
    H --> I[Admin review and regression evaluation]
```

## Verification boundary

The independent verifier checks source ID/version/title/page, finite similarity, passage containment in the exact retrieved text, clause-number binding and a complete ending. It records a SHA-256 hash of the source chunk for review. `Checked against source` means these checks passed; it is not certification that the underlying policy is factually correct or current beyond the trusted API's active-version/effective-date filter.

Only incomplete/no-match outcomes can cause one retry. It widens retrieval from 10 to 20, considers only new evidence and keeps the original authenticated identity, access classifications, required permissions and active-version filters. The original question remains the verification target. No evidence, ambiguous evidence, access denial, malformed evidence or retrieval failure stops the loop. At most two retrieval calls are possible. A failed verification never becomes a confident answer or an alternative permission grant.

The graph emits content-free verification metadata: status, reason code, attempt count, document ID/version, page, clause, chunk hash and verifier version. Low-cardinality Micrometer counters use only status/code/attempt count. Raw questions, document text, credentials and customer IDs do not enter these metrics.

## Feedback APIs and persistence

Chat responses now include the persisted assistant `messageId` and optional `verification`. Existing response fields remain compatible. Message IDs and verification metadata are added only by trusted server code. The chat turn, retrieval notice and verification row commit together; a failed/stale session write cannot produce a feedback target for an unsaved response.

- `PUT /api/v1/ai/messages/{messageId}/feedback`: CUSTOMER plus `knowledge:read` client permission and OAuth scope. Body `{"helpful":true}` or `{"helpful":false,"reason":"INCOMPLETE"}`. Negative reasons: `NOT_RELEVANT`, `INCORRECT`, `INCOMPLETE`, `OTHER`. Free-text corrections, identity fields, document substitutions and financial approvals are rejected.
- `GET /api/v1/ai/feedback/summary`: ADMIN plus `knowledge:manage` permission/scope. Returns up to 100 groups from the last 30 days, with negative feedback first. Groups include verification metadata, source document/version/clause, vote/reason and counts; they exclude questions, answers and customer identity.

A conditional PostgreSQL insert checks the immutable message/session ownership and canonical customer ID in the same statement as the write. Only assistant messages with server-owned verification records can receive votes. Replaying/changing a vote updates one row; concurrent votes cannot create duplicate ratings. Knowledge votes cannot confirm, execute, cancel or modify a transfer. Summary access does not grant access to source text: document retrieval still applies its own authorization rules.

Liquibase appends `ai-feedback-verification-008` with `ai_answer_verification` and `ai_answer_feedback`. A verified record requires source metadata/hash. Foreign keys couple votes to verified-answer records and cascade on message deletion. No raw source passage or correction text is stored. Document responses remain retrieval notices in saved chat history; verification and vote metadata restore alongside the notice after reload.

## User and admin workflow

Document answers show **Checked against source** only after passing verification. Customers can choose **Helpful** or **Not helpful**, select a reason and submit. Errors keep the prior vote; submissions are not automatically retried, and repeating the same vote is safe.

Administrators open **Administration → Bank documents → Answer feedback** to review grouped signals and refresh them. Negative feedback is a review signal, not a trusted correction. Review the referenced document and clause through existing authorized tools, add a synthetic regression question, and evaluate the proposed parser/retrieval change or new document version before publishing. Feedback never automatically rewrites documents, grants permissions, changes model weights or modifies system prompts.

The current review UI deliberately omits raw customer questions and free-text feedback. Administrators may need an authorized support conversation to understand a vague report. Tests/evaluation cover known scenarios; votes alone do not establish answer quality.

## Verification commands

```sh
./gradlew :libs:security-core:test :services:ai-orchestrator-service:test
./gradlew :services:ai-orchestrator-service:postgresTest --tests '*AnswerFeedbackPostgresTest'
npm --prefix frontend/internet-banking test
npm --prefix frontend/internet-banking run build
npm --prefix frontend/internet-banking run lint
# Against an authorized indexed test document, with private development credentials:
E2E_AI_KNOWLEDGE_ENABLED=true E2E_KNOWLEDGE_QUESTION='sprint nədir?' \
  npm --prefix frontend/internet-banking run test:e2e -- knowledge-feedback.spec.ts
# Against the seeded synthetic corpus:
python3 scripts/evaluate-retrieval.py --hybrid --verify-chat
```

The PostgreSQL tests provision an isolated database through Testcontainers and exercise real upserts, replay, concurrent voting, cross-customer denial, user-message rejection, restored history and admin summary privacy. HTTP tests cover roles/scopes, forged fields and malformed feedback. Retrieval tests cover grounding, invented numbers, missing duration, incomplete snippets, stop conditions, one retry and a real HTTP 403 without retry. The browser test checks both vote directions and a persisted vote after refresh while blocking financial POSTs.

## Workspace validation

The selected backend regression suites passed 99 tests: 92 host-run non-socket tests, two containerized HTTP retrieval tests and five PostgreSQL feedback tests. One pre-existing PostgreSQL-only transfer trigger assertion was skipped in the H2 suite. All 30 frontend unit tests, the TypeScript/Vite build, ESLint and Python script compilation passed. The live API check verified source metadata, replay-safe voting, cross-user denial, forged approval-field rejection, restored history and admin-only content-free review. The containerized browser journey passed Helpful/Not helpful submission and vote restoration after reload; financial POSTs were blocked.

An additional regression ensures a failed composite turn cannot advertise an earlier successful document lookup as a verified displayed answer. The seeded-corpus `--verify-chat` evaluator was added but was not run against the user's current document library, because it contains different documents; the library was not reseeded or modified for testing.

A private orchestrator-schema backup preceded the additive migration. Gateway, orchestrator and frontend were rebuilt and redeployed. Builder heap defaults are now bounded (Gradle 256 MiB, Node 768 MiB) to reduce memory pressure on the local demo engine; these affect build processes, not application runtime heaps. The upload scanner still needed a restart after the combined test/build load. No chat service was paused for validation, and no financial operation was executed.

Final rollout checks passed for the exact sprint and epic clauses, citations and owned saved-history reads. The upload scanner's network health probe passed after recovery. The source documents and access rules were unchanged.

## How every document is answered

The same rules apply to PDF, Word, Markdown and text files, with or without numbered clauses.

- The section the model selects for the question is quoted, ending at a complete sentence, list item or table row.
- When one phrase clearly answers the question, it is shown first. It is copied from the source, never generated.
- If the question fits several products, the assistant lists them and asks which one is meant.
- No answer is given when the question is about a product the documents do not describe.
