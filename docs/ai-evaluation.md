# AI evaluation status

Graph node execution records `minibank.ai.graph.node.duration` using Micrometer, tagged only with the fixed graph node name and success/error outcome. It excludes prompts, credentials, identity, account data and tool results. Model token usage is not yet recorded.

Run existing deterministic tests with `./gradlew :libs:security-core:test :libs:ai-banking-tools:test :services:ai-orchestrator-service:test :services:ai-knowledge-service:test`. See `infra/docker/ai-test.Dockerfile` for the containerized runner. AI-04's transaction-history test was failing in the last full run; no current passing result is implied here.

The requested evaluation is incomplete: the 100-conversation dataset, tool and financial-action evaluation, RAG recall/citation dataset, configurable thresholds, CI report, real Qwen opt-in run, Testcontainers and Playwright AI journeys have not been implemented or measured. Document retrieval, confirmation workflows and several specialist agents are not yet implemented, so metrics for those capabilities cannot be honestly reported. No benchmark or success rate is claimed.

AI-08 adds an executable retrieval-only smoke evaluation: `python3 scripts/evaluate-retrieval.py --k 1 --hybrid`. The three seeded synthetic questions achieved recall@1 and recall@3 of 1.0 against real Ollama embeddings and pgvector in the local stack. This does not measure broad language coverage, generative citation accuracy or adversarial performance. See [AI-08](ai-knowledge-rag.md).
