# AI-01 foundation

AI-02 now provides subject-bound session continuity and specialist routing on the chat endpoint; see [the orchestration contract](ai-orchestration.md). The original stateless description below records the foundation behavior and is superseded for chat by AI-02.

The optional `ai` Compose profile adds independently deployable ai-orchestrator-service and ai-knowledge-service. `ai-common` contains Java record DTOs only; `ai-banking-tools` contains the safe demo-currency tool and pinned LangChain4j dependency declarations. Existing banking services and their business contracts are unchanged. Gateway's new AI route and shared authorization policy are the integration additions.

## Verified dependency selection

No LangChain4j/LangGraph4j artifacts were installed before this change. The selected versions are LangChain4j 1.13.0 and LangGraph4j core 1.8.12. The latter's official tagged parent declares LangChain4j 1.13.0: https://github.com/langgraph4j/langgraph4j/blob/v1.8.12/pom.xml. The Ollama adapter uses the actual ChatModel, OllamaChatModel builder, AiServices, and OllamaEmbeddingModel APIs; graph execution uses StateGraph/AgentState. Dependency insight is part of `infra/docker/ai-test.Dockerfile`. There are no Spring AI or LangChain4j Spring starter dependencies, avoiding a second application configuration lifecycle.

## Start locally

```sh
python3 scripts/init-env.py --upgrade
docker compose --profile ai up --build -d
# Verify model pulls and readiness separately; downloads can take several minutes:
ollama list
docker compose --profile ai exec ai-orchestrator-service curl -fsS http://localhost:8080/actuator/health/readiness
docker compose --profile ai exec ai-knowledge-service curl -fsS http://localhost:8080/actuator/health/readiness
```

Allow at least 12 GB free RAM for qwen3:8b plus the banking stack; CPU inference can be slow. Ollama runs on the local host; install qwen3:8b and nomic-embed-text before starting the AI services. Schema bootstrap adds ai_orchestrator and ai_knowledge to the existing shared minibank database with separate roles. Preserve existing database and model volumes.

OLLAMA_BASE_URL defaults to http://host.docker.internal:11434. Chat settings are AI_TEMPERATURE (0.2), AI_CONTEXT_WINDOW (8192), AI_MAX_OUTPUT_TOKENS (1024), AI_TIMEOUT_SECONDS (120), AI_MAX_CONCURRENCY (2), and AI_THINK (false). Embeddings use AI_EMBED_TIMEOUT_SECONDS (60). Gateway's route timeout is AI_GATEWAY_TIMEOUT_MS (180000); size this to cover tool round trips. Environment settings are validated at model construction. Do not configure public/remote inference endpoints for sensitive data.

## Contract and security

Authenticated GET /api/v1/ai/health returns 200 only after the actual configured chat model invokes the safe tool. POST /api/v1/ai/chat accepts `{ "message": "What demo currency is supported?" }` and an optional UUID conversationId. It returns conversationId, answer, model and correlationId. A conversation ID is an opaque client correlation value; AI-01 is stateless and does not load prior messages. There is no cross-user conversation retrieval. See `docs/openapi/ai-foundation.json`.

Gateway and orchestrator validate Keycloak tokens. Authentication headers and credentials are never included in model messages. Token-shaped messages are rejected as a defense in depth measure; users must not submit secrets or PII. Raw prompts, completions and reasoning are not logged or stored. Audit records contain only actor, outcome, time and correlation. No banking mutation APIs or credentials are exposed as model tools. The model's text is untrusted and does not authorize an operation.

Readiness starts DOWN and probes the configured model using the same thinking setting used by chat. Tool execution must be observed; mentioning AZN alone does not pass. The knowledge probe performs a real embedding. A failed probe leaves readiness DOWN while the process remains available for recovery. No silent model fallback or thinking-mode fallback is applied.

## Tests

```sh
docker build -f infra/docker/ai-test.Dockerfile -t minibank-ai-tests .
# Or with host Java 21 and Gradle available:
./gradlew :services:ai-orchestrator-service:test :services:ai-knowledge-service:test
```

Integration tests use real LangChain4j HTTP clients and a deterministic local Ollama-protocol server to verify disabled-thinking tool round trips, graph execution and embedding parsing. These tests do not prove qwen3 inference behavior on hardware. Live model pulls, actual qwen3 tool execution, embedding inference and full authenticated Gateway chat must be checked separately and reported without treating fixture tests as a live-model pass.

## Verification recorded for this implementation

Both service Docker images built successfully against the pinned artifacts. The Docker test runner passed 25 tests: 16 shared security policy tests, six orchestrator protocol/concurrency/input tests, one embedding protocol test, and two Spring context/Liquibase startup tests. A temporary private Ollama-protocol fixture also verified both services against the real PostgreSQL schemas and an authenticated Keycloak chat/health request. The fixture was removed afterward; it is not a runtime fallback.

Live qwen3:8b and nomic-embed-text inference is a separate check. The local Docker engine has about 8 GB total RAM; the combined banking/model stack may need more. Model downloads and readiness must complete before reporting real-model chat/tool validation. Run `python3 scripts/smoke-ai.py` against the enabled Gateway once readiness is UP. The script checks real Keycloak authorization, configured model/tool readiness, response correlation and token-input rejection without printing credentials or generated answers.

For this local engine, allocate at least 12 GB to Docker before starting the AI applications; the existing banking containers consume roughly 4 GB and the qwen3:8b download is about 5.2 GB before runtime overhead. The AI applications were stopped after fixture/startup verification to avoid loading the model on the current 8 GB engine. Ollama and its model initializer can cache downloads without serving chat. After increasing memory, rerun the documented profile startup and `scripts/smoke-ai.py`; a 503 until the actual tool probe passes is intentional.

## Ollama on the Docker Desktop host

The optional override routes both AI services to the host Ollama server, avoiding a second model instance inside Docker:

```sh
ollama pull qwen3:8b   # or set AI_CHAT_MODEL in .env to another installed tool-calling model
ollama pull nomic-embed-text
docker compose -f docker-compose.yml -f docker-compose.host-ollama.yml --profile ai up -d ai-orchestrator-service ai-knowledge-service
```

The host server must accept connections from Docker Desktop at `host.docker.internal:11434`. Keep access restricted to the local machine and Docker network; do not expose Ollama publicly. The AI applications still perform readiness checks against the host models. The override does not stop or delete the existing Docker Ollama container or its model volume.
