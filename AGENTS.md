# Repository Guidelines

MiniBank is an Internet Banking demo with an AI assistant. It runs locally on synthetic data only. Read [docs/agent-instructions.md](docs/agent-instructions.md) before changing code: it holds the full architecture, security and banking rules. For conversational banking or transfer approval, also read [skills/minibank-agents/SKILL.md](skills/minibank-agents/SKILL.md).

## Project Structure

- `apps/api-gateway`: Spring Cloud Gateway (WebFlux), the entry point for browser API traffic.
- `services/{customer,account,card,transfer,loan,deposit}-service`: banking services, each owning its own schema.
- `services/ai-orchestrator-service`: chat, agent routing and transfer approval.
- `services/ai-knowledge-service`: bank document ingestion and retrieval.
- `libs/`: shared security, HTTP and AI code. No domain entities.
- `frontend/internet-banking`: React, TypeScript and Ant Design.
- `infra/docker`, `scripts`, `docs`: images and realm setup, local tooling, documentation.

## Build, Test and Run

Backend needs JDK 21; frontend needs Node 22.12+.

```sh
./gradlew build            # Compile and run unit tests
docker build -f infra/docker/postgres-vector.Dockerfile -t minibank-postgres-vector:17.6-0.8.2 .
./gradlew postgresTest     # Integration tests; needs Docker and the image above

cd frontend/internet-banking
npm ci
npm run lint && npm run typecheck && npm test && npm run build
```

See [README.md](README.md) to start and seed the full stack. Update it in the same change whenever features, setup, configuration, commands or known issues change.

## Coding Style

Follow the surrounding code and avoid unrelated reformatting. Use `BigDecimal` for money, never `float` or `double`. Add new Liquibase changesets; never edit existing ones.

## Banking Rules

- Only account-service changes current-account balances.
- Retry a financial operation with its original idempotency key and operation ID.
- A timeout is not a failure. Keep the operation pending until account-service returns a durable outcome.
- The AI may prepare a transfer, but only the customer's explicit confirmation can execute it.
- Derive customer identity from the validated token, never from request data.

## Testing

Add a regression test with every bug fix. Use PostgreSQL tests for locking, constraints and money movement; H2 alone is not enough. Report any check you could not run.

## Commits and Pull Requests

Use concise, imperative subjects and keep each commit to one change. Pull requests explain the purpose, behavior changes and tests run, with screenshots for UI changes.

## Security

Never commit credentials, keys or real customer data. Create a private `.env` with `python3 scripts/init-env.py`; `.env` and `env_copy` are ignored by git.
