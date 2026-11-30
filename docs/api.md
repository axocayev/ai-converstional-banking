# MiniBank API

All public requests go through Gateway `http://localhost:8080/api/v1`. Use Keycloak bearer authentication and an optional `X-Correlation-ID`. Tokens are never saved by demo scripts. OpenAPI contracts live in `docs/openapi`; HTTP examples live in `docs/examples`.

| Resource | Customer operations |
| --- | --- |
| customers | GET/PATCH `/customers/me` |
| accounts | GET `/accounts`, `/accounts/{id}`, `/accounts/{id}/transactions?page=0&size=10` |
| transfers | POST/GET `/transfers`, GET `/transfers/{id}` |
| cards | GET `/cards/products`, POST/GET `/cards/orders`, GET `/cards`, POST `/cards/{id}/activate` |
| loans | GET `/loans/products`, POST/GET `/loans/applications`, GET `/loans` |
| deposits | GET `/deposits/products`, POST/GET `/deposits/applications`, GET `/deposits` |

Transfers, card orders, loan applications and deposit applications require `Idempotency-Key`. Reuse the same key and payload after a timeout. PENDING outcomes require reconciliation; creating a new request can create a second legitimate operation. The account ledger is the authoritative record.

Staff routes and assignment rules are described in [operator-admin.md](operator-admin.md). Internal posting APIs are accessible only with allowlisted client credentials and service scopes. They are never browser APIs. Customer IDs supplied in a URL or body confer no ownership.

Errors include HTTP status, business code, message, field errors and correlation ID. A missing or invalid token returns 401; insufficient role, scope or assignment returns 403. Financial conflicts return the documented business error without partially posting a transfer.

AI-03 adds the read-only `/api/v1/accounts/transfer-preview` contract and independently verified dual-token delegation to the existing customer REST routes. See [secure banking tools](ai-banking-tools.md) for exact method/scope allowlists and minimal projections. `X-Customer-Authorization` alone never confers ownership; both signed tokens and target-service checks are required for service-originated requests.
