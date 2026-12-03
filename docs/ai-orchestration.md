AI-07: the TRANSFER branch now uses [durable preparation and separate human approval](ai-transfer-agent.md). Chat and graph state cannot authorize execution.

# AI-02 stateful multi-agent orchestration

AI-03 extension: when `AI_BANKING_TOOLS_ENABLED=true`, ACCOUNT, LOAN and DEPOSIT nodes use [Secure Banking Tools](ai-banking-tools.md). Typed authorization denials terminate the graph. Other capabilities retain explicit NOT_CONFIGURED responses; financial execution is not connected to chat. The design below describes the original AI-02 foundation.

The existing authenticated `POST /api/v1/ai/chat` now invokes a real LangGraph4j StateGraph. Qwen3:8b classifies topics through LangChain4j; injected read-only mock specialists produce clearly labeled responses. Banking services, balances, application decisions and posting APIs are untouched. Mock specialists are deliberate AI-02 capability boundaries, not simulated customer balances or approvals.

```mermaid
flowchart TD
    START --> supervisor
    supervisor -->|ACCOUNT| account[AccountAgent]
    supervisor -->|TRANSFER| transfer[TransferAgent]
    supervisor -->|TRANSFER_HISTORY| history[TransferHistoryAgent]
    supervisor -->|LOAN| loan[LoanAgent]
    supervisor -->|DEPOSIT| deposit[DepositAgent]
    supervisor -->|KNOWLEDGE| knowledge[KnowledgeAgent]
    supervisor -->|CLARIFICATION| clarification[ClarificationAgent]
    supervisor -->|UNSUPPORTED| unsupported[UnsupportedAgent]
    account & transfer & history & loan & deposit & knowledge & clarification & unsupported --> tool[tool_retriever]
    tool -->|next topic, at most 3| supervisor
    tool -->|done or failure| response
    response --> END
```

## State and trust boundaries

`BankingAgentState` includes sessionId, authenticatedSubject, customerId, userMessage, conversationSummary, detectedIntent, selectedAgent, toolResults, sourceReferences, pendingActionId, approvalState, error and response. It additionally tracks traceId, cursor, steps and accumulated answers. Missing customer/action IDs use an empty-string graph sentinel; the durable customer column can be null for staff. `pendingActionId` remains empty and `approvalState` remains NOT_REQUIRED in this epic.

The request provides only a message and optional conversationId. The validated JWT subject is authoritative. The orchestrator resolves canonical customerId through the existing customer-service `/api/v1/me` contract, forwarding the bearer token only to that trusted HTTP endpoint and verifying its returned subject. Identity is never inferred by a model or accepted from message text, classifier output or tool results.

State construction pins an immutable identity record. Node patches cannot update session, subject, customer, input message, trace or approval fields. Tools return typed results rather than arbitrary identity-bearing state. The model sees only the user message, the server's bounded topic summary and, when [short-term memory](ai-memory.md) is on, up to four earlier redacted customer messages, with no authentication headers, subject, customer ID or credentials. Classifier JSON with extra fields is rejected. Graph logs contain trace, node, intent and outcome; state stringification redacts message/identity.

## Routing and bounds

IntentRouter asks the model for an exact JSON object such as `{"intents":["ACCOUNT","LOAN"],"language":"en"}`. Values must be recognized, distinct, and limited to three. CLARIFICATION/UNSUPPORTED must stand alone. There are no keyword rules: if the model is unavailable or its output is invalid after AI_ROUTING_ATTEMPTS (default 1, maximum 2), the request fails and no banking action is performed. The detected language is saved with the conversation, so a reply without words keeps it.

A customer who wants a new loan or deposit sees the current products and where to apply. The assistant never submits an application.

All agents read messages through `Interpreter`, at temperature 0, and validate the result. Account UUIDs and account numbers are replaced with `ID1`, `ID2` before the model sees a message about accounts or transfers.

Supervisor classifies once per turn, then selects each topic in order. Every specialist is an injected Spring component; AgentNode bounds attempts with AI_AGENT_ATTEMPTS (default 1, maximum 2). ToolRetrieverNode currently records NOT_CONFIGURED and returns no fabricated sources. Failures terminate composite handoffs and produce a sanitized response with the trace reference. Graph node guards cap work at 12 steps; LangGraph4j CompileConfig recursionLimit is independently set to 16. Model timeout and token limits apply per provider call; the shared concurrency permit spans the entire graph. Size the Gateway timeout to cover the configured routing attempts plus identity and database work.

## Session continuity

Omit conversationId to create a server-generated session. Return the response conversationId on subsequent messages. Unknown IDs and IDs owned by another subject/customer return 404. `ai_graph_sessions` stores subject/customer binding, a bounded topic/outcome summary, version and timestamp; it does not persist raw messages, full answers or tool payloads. Summaries are provided to the classifier on later turns. Every request builds a fresh execution graph from trusted session context; full resumable checkpoints and pending financial approvals are outside AI-02.

Optimistic session version updates reject concurrent lost updates with 409. There are no financial side effects to replay. TraceId is the existing response correlationId and remains constant across all graph nodes in one request. A fresh correlation ID is generated when the caller does not supply a valid one; callers may reuse an ID for related requests. The subject-bound session ID provides conversation continuity.

## Local execution and tests

Use [AI foundation setup](ai-foundation.md), allocate sufficient model memory, and start the `ai` Compose profile. Liquibase creates the session table in the orchestrator's own schema. No new Keycloak role or banking contract is required. The existing `scripts/smoke-ai.py` now checks session continuation and cross-user denial as well as authenticated health/chat.

```sh
python3 scripts/init-env.py --upgrade
docker compose --profile ai up --build -d
docker build -f infra/docker/ai-test.Dockerfile -t minibank-ai-tests .
# Inspect actual installed bytecode without guessing APIs:
docker build -f infra/docker/ai-api-inspect.Dockerfile -t minibank-ai-api-inspect .
# Host Java 21 alternative:
./gradlew :services:ai-orchestrator-service:test
```

The pinned release remains LangGraph4j 1.8.12 with LangChain4j 1.13.0. StateGraph constructors, addConditionalEdges, AsyncEdgeAction, CompiledGraph.invoke and CompileConfig.Builder.recursionLimit were inspected from the resolved jar with javap. Tests execute those actual APIs. Protocol fixtures exercise the actual Qwen Ollama adapter while deterministic classifier/agent doubles test every route, composite dispatch, failures and identity attacks. Session tests cover persistence, owner binding and concurrent version conflicts. Fixture passes are not evidence of live Qwen inference. See `docs/verification.md` for executed results.

## Recorded verification

The expanded AI/security runner passed 36 tests. The orchestrator Docker image built successfully. A private protocol fixture then passed the Gateway/Keycloak/PostgreSQL smoke flow, including session continuation and cross-user 404 denial, and was removed. The real Ollama configuration was restored with the orchestrator stopped to preserve the existing 8 GB engine's banking workload. Live Qwen3 classification is not claimed as verified. No financial posting, application decision or account mutation occurred during these graph tests.
