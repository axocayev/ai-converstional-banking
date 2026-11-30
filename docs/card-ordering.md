# EPIC-05 — Card products and ordering

## Model and API

Card-service owns `card_products`, `card_orders`, `cards`, append-only `card_audit` and transactional `card_outbox` in its own database. Account/customer references are UUID values, never cross-service foreign keys. API DTOs are immutable records. Fees use `BigDecimal` and decimal strings in JSON.

Liquibase seeds **Standard Debit** (AZN, annual fee 0.00) and **Premium Debit** (AZN, annual fee 30.00). The catalogue returns active products. Fees are informational: this epic does not collect annual fees or mutate account balances. Product administration and physical-card fulfillment are outside this workflow.

| Endpoint | Permission and behavior |
| --- | --- |
| `GET /api/v1/cards/products` | CUSTOMER + `cards:order`; active products |
| `POST /api/v1/cards/orders` | CUSTOMER + `cards:order`; requires `Idempotency-Key` |
| `GET /api/v1/cards/orders` | Own latest 100 orders |
| `GET /api/v1/cards/orders/{id}` | Own order; foreign IDs return 404 |
| `GET /api/v1/cards` and `GET /api/v1/cards/{id}` | Own issued cards |
| `POST /api/v1/cards/{id}/activate` | Own unexpired card; active account required |
| `GET /api/v1/cards/orders/review` | BANK_OPERATOR + `applications:review`; paged pending orders in assigned customer scope |
| `POST /api/v1/cards/orders/{id}/approve` | BANK_OPERATOR + `applications:review` + `cards:approve` |
| `POST /api/v1/cards/orders/{id}/reject` | Same operator permissions; nonblank reason up to 250 characters |

Every permission above requires both its client-role authority and OAuth scope. ADMIN does not inherit operator/customer rights. The old `POST /api/v1/cards` request API is retired; use `/orders`. See [OpenAPI](openapi/card-service.openapi.json) and [requests](examples/cards.http).

## Identity and eligibility

Customer IDs come exclusively from validated Keycloak subjects and customer-service. Request DTOs accept only account/product IDs; submitted ownership fields are rejected. Ordering and activation use the existing scoped ownership API with the original customer JWT as independently validated delegated proof.

A new `GET /internal/v1/accounts/{id}/card-eligibility` endpoint accepts only `card-service` with SERVICE, account-service audience and `internal:accounts:cards:validate`. It derives the owner from persisted account data and resolves that owner's canonical identity. It accepts no customer identity parameter. Card-service compares the returned canonical owner/currency and requires ACTIVE status when ordering, approving and activating. This permits operator approval without retaining or replaying customer access tokens. Account/customer failures fail closed; no local ownership guess or cross-service SQL is used.

Approval also resolves the recorded subject again, so a blocked/missing customer cannot receive a newly issued card. Rejection remains possible when upstream eligibility is unavailable. Eligibility is an HTTP precondition, not an atomic transaction with account/customer-service: a later account block does not automatically change an existing card's status. Payment authorization is outside this simulated-card epic.

## State, idempotency and audit

Orders start REQUESTED. Rejection is terminal. Approval and issuance run in one local transaction: record APPROVED, create one INACTIVE card, move the order to ISSUED, append audit records and CardIssued outbox entry. APPROVED is an intermediate state recorded in audit; it is not a separately committed fulfillment stage. Any failure rolls back all issuance effects. A unique order/card relationship and pessimistic order lock prevent duplicate issuance. Repeated approval of ISSUED returns the same order; repeated rejection with the same reason succeeds, while incompatible decisions return 409.

`Idempotency-Key` is scoped to the authenticated subject and must match `[A-Za-z0-9._:-]{1,128}`; `legacy:` is reserved. Reuse the key and identical account/product request across retries. The same request returns the original order ID **at its current status**; changing the payload returns 409. Product row locking serializes identical order races; a unique subject/key constraint protects races across products. A new key intentionally creates another order.

Cards store only a string such as `**** **** **** 1234` plus a synthetic expiry month. Only four display digits are generated: there is no underlying PAN, CVV, PIN, network credential or payment capability. Display suffixes may collide and are never lookup keys. Activation is idempotent; BLOCKED or expired cards cannot be reactivated. Activation does not depend on the product still being offered for new orders.

Orders retain creator, reviewer, review time, rejection reason, update time and version. Cards retain creation/update/activation times and version. Audit records preserve REQUESTED, APPROVED, REJECTED, ISSUED and ACTIVATED actions with actor subjects. PostgreSQL rejects audit edits/deletes and issued-card identity changes.

## Outbox and RabbitMQ

CardOrdered and CardIssued are persisted in the same transaction as their domain changes. Payloads contain schema version 1, event ID/type/time, order/customer/account/product UUIDs and, for issuance, card UUID. They contain no credentials or card secrets.

With `CARD_EVENTS_ENABLED=true` (default), a scheduled worker locks pending rows using `FOR UPDATE SKIP LOCKED`, sends persistent JSON to durable topic exchange `minibank.cards`, and requires a publisher ACK with no mandatory return before marking delivery. Durable queue `minibank.cards.events` binds `card.#`. Routing keys are `card.ordered` and `card.issued`. Consumers must deduplicate stable event/message UUIDs: delivery is **at least once**, including a crash after broker ACK but before database commit. An unpublished CardOrdered prevents CardIssued overtaking it for the same order.

Failures remain pending with exponential backoff (up to 256 seconds); only exception type is stored, and credentials/payloads are not logged. `CARD_OUTBOX_DELAY_MS` defaults to 2000. `CARD_EVENTS_ENABLED=false` disables publishing, topology declaration, scheduling and card-service Rabbit health; outbox records remain durable for later enablement. When enabled, supply `RABBITMQ_USER` and `RABBITMQ_PASSWORD` through the environment; disabling publication requires no broker credentials. Other Compose services still use RabbitMQ. The demo queue has no automatic consumer; inspect it in RabbitMQ management or bind a consumer-owned queue. Application correctness does not depend on immediate broker availability.

The publisher follows [Spring AMQP's correlated confirm/return contract](https://docs.spring.io/spring-amqp/reference/amqp/template.html).

## Upgrade and verification

```sh
python3 scripts/init-env.py --upgrade
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py  # New operator permission and internal scope; preserves user subjects.
python3 scripts/seed-dev-customers.py
python3 scripts/smoke.py
python3 scripts/smoke-auth.py
python3 scripts/smoke-cards.py
./gradlew test :services:card-service:postgresTest
```

Existing request-only `cards` rows are archived in `legacy_card_requests` and copied to REQUESTED orders using their original IDs/subjects/account references, Standard Debit, and reserved legacy keys. Canonical IDs are preserved or bound from the signed subject before self-service access. Archived labels remain available for migration audit. No legacy request is automatically issued. Legacy creation predates the outbox and is not retroactively published as CardOrdered; approval still publishes CardIssued. Published earlier Liquibase changesets are unchanged.

Tests cover JWT 401/403 behavior, product seeds, validation, forged identity/foreign account/card/order access, operator scopes, inactive/mismatched accounts, blocked customers, idempotency, rejection, rollback, activation, synthetic-only identifiers, migration and outbox retry/ordering. PostgreSQL Testcontainers additionally runs the HTTP contract, concurrent order/approval races, mask/audit constraints and legacy migration. See [verification](verification.md) for completed checks and environment limitations.
