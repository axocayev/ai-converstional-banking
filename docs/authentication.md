# EPIC-02 — Authentication and authorization

## Identity and permissions

Keycloak owns credentials and issues all application tokens in the `minibank` realm. MiniBank has no password store or token-issuance endpoint. The SPA uses Authorization Code with S256 PKCE, with implicit and password grants disabled on `internet-banking`. Access/refresh tokens stay in the adapter's memory; reload establishes a fresh OIDC session. No bearer or refresh token is written to localStorage or sessionStorage by MiniBank.

| Realm role | API client permissions / optional OAuth scopes |
| --- | --- |
| `CUSTOMER` | `accounts:read`, `accounts:open`, `transfers:create`, `cards:order`, `loans:apply`, `deposits:open` |
| `BANK_OPERATOR` | `applications:review`, `loans:approve`, `customers:read`, `customers:manage`, `cards:approve` |
| `ADMIN` | `products:manage`, `users:manage`, `loans:approve` |

`accounts:open` is an additional permission for EPIC-01's existing account-creation endpoint, so `accounts:read` never authorizes a write. Roles are not a hierarchy: ADMIN does not imply operator privileges or ownership of customer accounts. Customer profile registration and current-user access require the relevant human role; all financial resource actions require the permission and its OAuth scope as well.

Realm roles are composites of `minibank-api` client roles. Every token-issuing client also has Keycloak's standard `oidc-sub-mapper`; this preserves the actual Keycloak user ID in access tokens when default scopes are removed. No username/email fallback is used. A mapper places roles in `realm_access.roles` and permissions in `resource_access.minibank-api.roles`. Role-restricted optional client scopes populate `scope`. Requesting an operator scope as a customer cannot grant the corresponding client permission or role. `KeycloakAuthorities` produces `ROLE_*`, `PERM_*`, and `SCOPE_*` authorities and ignores unrelated client roles. `AccessPolicy` requires all three for scoped human operations.

## Enforcement and responses

Both gateway and each service independently validate RS256 signatures against the realm JWKS, the exact issuer, required audience, and timestamps. `exp`, `iat`, a nonempty subject and audience are required. Spring's default clock skew applies (60 seconds). Human access tokens require audience `minibank-api`; service tokens require the receiving service's audience. The edge never accepts service credentials.

Missing, malformed, bad-signature, expired or wrong-audience tokens produce **401**, a Bearer challenge and the standard `UNAUTHORIZED` error. A valid token with insufficient role, permission, scope or internal caller privileges produces **403 / FORBIDDEN**. Unknown or foreign customer-owned records return **404**, preventing resource enumeration. Forged ownership fields/parameters return **400**. Identity/account-service failures fail closed with **503**, never a guessed or caller-supplied identity.

The edge forwards the same bearer token for human requests and denies `/internal/**`. Domain services run the same shared policy when contacted directly. Loan approval also has method security to protect operator operations after URL routing. EPIC-07 loan decisions accept SUBMITTED applications and require BANK_OPERATOR or ADMIN plus loans:approve permission/scope. A row lock and version serialize decisions; identical approvals are idempotent. Approval is durable before its account-service credit, and uncertain outcomes remain pending for reconciliation.

## Canonical Customer IDs and ownership

`GET /api/v1/me` returns `subject`, `customerId`, `username`, `roles`, and granted `permissions`. Customer IDs are resolved only for CUSTOMER identities; staff receive a null Customer ID. Customer-service exclusively owns its profile aggregate and `customer_identities`, with a subject primary key and a unique, immutable UUID. Provisioning handles concurrent inserts transactionally. Neither email nor editable Keycloak profile attributes establish ownership.

Every customer-owned domain row records the canonical UUID plus its original immutable subject. Queries require both. Public DTOs contain no ownership fields; unknown JSON properties and `customerId`, `ownerSubject`, or `subject` query parameters are rejected. No customer header is used as authority. Cards verify the referenced account; transfers verify the source account. A recipient account reference does not authorize reading or debiting it.

For existing data, Liquibase seeds the registry from each subject's earliest customer profile UUID. Subjects without a profile receive a random stable mapping on first access. Financial services lazily bind legacy rows with a null Customer ID only when their stored subject equals the authenticated subject. This preserves existing records without cross-service SQL or trusting client IDs. EPIC-03 migrates the aggregate to use its canonical Customer ID as its primary key and archives previous profile registrations. See [customer management](customer-management.md).

## Scoped internal calls

Five confidential clients (`account-service`, `card-service`, `transfer-service`, `loan-service`, `deposit-service`) use `client_credentials`. Their private secrets come from environment variables. Only service accounts receive the internal `SERVICE` role. Human clients cannot request internal scopes. Full-scope access and all interactive grants are disabled for service clients.

| Internal endpoint | Accepted callers | Scope and target audience |
| --- | --- | --- |
| `GET /internal/v1/customer-identities/resolve?subject=…` | All five domain service clients above | `internal:customers:resolve` / `customer-service` |
| `GET /internal/v1/customers/{id}/eligibility` | All five domain clients | `internal:customers:eligibility` / `customer-service` |
| `GET /internal/v1/accounts/{id}/ownership` | Card and transfer only | `internal:accounts:ownership` / `account-service` |

Each call requires SERVICE, the exact scope, target audience, and an allowlisted signed `azp`. Ownership checks additionally validate the original customer JWT in `X-Customer-Authorization`; submitted customer IDs are rejected. Public handlers forward the authenticated customer access token as delegated proof. Service tokens cannot use public customer or operator APIs.

Spring's `AuthorizedClientServiceOAuth2AuthorizedClientManager` obtains and caches tokens in memory, with separate client registrations requesting one target scope each. Customer access tokens are forwarded only as independently validated delegated proof for account ownership and initial customer-authorized postings. EPIC-06 retains an immutable authorization bound to an exact transfer, allowing transfer-service to retry that same operation with scoped service credentials; it stores no customer token. Refresh tokens are never forwarded. Correlation IDs are forwarded. Tokens and credentials are not logged. Resource-call HTTP timeouts are bounded.

## React session lifecycle

`AuthProvider` initializes OIDC once, loads `/api/v1/me`, exposes `login`, `logout`, `hasRole`, and `can`, and refreshes tokens proactively. Refresh failure clears tokens and identity and selects the expired-session page. API 401 clears tokens; API 403 retains the session. `ProtectedRoute` enforces role/permission access for customer, operator and admin workspaces. These UI guards complement server checks and are not an authorization boundary.

Routes `/login`, `/401`, `/403`, and `/session-expired` provide sign-in, access-denied and recovery paths. Logout redirects through Keycloak and returns to `/login`. Already issued stateless access tokens remain valid until expiry; ending the SSO session prevents subsequent refresh. The operator workspace reviews actual loan applications and can approve when permitted; the admin workspace displays granted permissions and supports loan decisions when loans:approve is granted. Product/user management permissions and namespaces are defined, but their business workflows are not implemented in this epic.

## Local development and upgrade

The realm with synthetic users and the password-grant `minibank-smoke` client exists only in `infra/docker/keycloak/dev/minibank-realm.json`, mounted by the local Compose stack. Passwords and service secrets are `${ENVIRONMENT_VARIABLE}` references. Read credentials only from private `.env`; no fixed demo password is documented or committed.

```sh
# New checkout:
python3 scripts/init-env.py
# Existing EPIC-01 checkout instead:
python3 scripts/init-env.py --upgrade

# Then:
docker compose up --build -d --wait --wait-timeout 600
python3 scripts/provision-dev-realm.py
python3 scripts/seed-dev-customers.py
python3 scripts/smoke.py
python3 scripts/smoke-auth.py
```

The upgrade option appends missing local keys and preserves all existing values. Keycloak skips an existing realm on startup import; the provisioning script uses its admin API to reconcile development clients, roles, scopes and mappers while preserving user IDs and existing passwords. Do not reset Keycloak storage as an upgrade mechanism: a regenerated user subject cannot inherit the previous user's ownership links.

For public deployment, provision a separate production realm without synthetic users or the smoke client, use HTTPS, register exact production redirects, remove the development import mount, and supply confidential credentials through the deployment environment. Production user management remains in Keycloak.

## Tests and references

`./gradlew test` includes real cryptographic decoder tests, gateway/service HTTP security tests, stable identity mapping, ownership tampering, wrong-role/operator-scope denials, internal audience/scope/client restrictions, and a client-credentials HTTP test with token caching. Test-only RSA keys are generated per process and never included in application jars. These are fixtures for Spring JWT validation, not an application token issuer.

`npm test --prefix frontend/internet-banking` covers PKCE initialization, permission helpers, protected-route destinations, token refresh failures and distinct 401/403 handling. `scripts/smoke-auth.py` uses real Keycloak-issued tokens for roles, scopes, signature tampering, horizontal attacks and client credentials against Compose. Expiration, missing-expiration and missing-subject rejection are covered by offline Java tests. See [verification](verification.md) for the actual checks completed and environmental limits.

Implementation follows [Spring Security JWT resource-server guidance](https://docs.spring.io/spring-security/reference/reactive/oauth2/resource-server/jwt.html) and [Keycloak role, client-scope and service-account configuration](https://www.keycloak.org/docs/latest/server_admin/index.html).

Optional real-browser checks (Chromium must be installed):

```sh
npm install --prefix /tmp/minibank-browser playwright-core@1.58.2 --no-audit --no-fund
NODE_PATH=/tmp/minibank-browser/node_modules CHROME_PATH=/path/to/chromium node scripts/smoke-browser.cjs
```

The browser script reads private local credentials, verifies PKCE on the authorization request, tests customer/operator/admin routing and logout, and checks browser storage for bearer/refresh tokens. To exercise the expired-session UI without changing the realm, it advances only the browser page's clock and denies a refresh request. It does not generate tokens or alter server token lifetimes. `BROWSER_BASE_URL` changes the UI URL; `BROWSER_HOST_RULES` optionally supplies Chromium host mappings for a container test runner.

The explicit subject mapper follows [Keycloak 26.4.2's standard SubMapper](https://github.com/keycloak/keycloak/blob/26.4.2/services/src/main/java/org/keycloak/protocol/oidc/mappers/SubMapper.java).

EPIC-04 adds narrowly scoped transfer, disbursement, funding and operation-read contracts. See [accounts and ledger](account-ledger.md) for the caller matrix and delegation requirements.

EPIC-05 adds operator `cards:approve` (alongside `applications:review`) and the card-only `internal:accounts:cards:validate` scope. Account-service derives eligibility from persisted ownership; approval does not store customer tokens. See [card ordering](card-ordering.md).

See [internal transfers](internal-transfers.md) for operation-bound durable authorization, signed-caller restrictions, terminal receipts, and the fresh-customer-proof requirement when a crash preceded initial authorization.

EPIC-07 adds the loan-only `internal:accounts:loans:validate` receiving-account read and loan-only disbursement outcome read. ADMIN receives an explicit loans:approve permission in development; it does not inherit BANK_OPERATOR or customer ownership. See [loan guide](loan-products-applications.md).

Deposit applications require CUSTOMER role plus deposits:open permission and scope. A scoped deposit-service client can read account eligibility and funding outcomes; account-service also requires the original customer bearer token for a new deposit funding authorization. Once authorized, a machine token may retry that exact stable operation without retaining the customer's token. Public deposit reads filter by canonical Customer ID and are never authorized by a submitted customerId.

### Local redirect URLs

The SPA client explicitly allows `http://localhost:3000`, `http://127.0.0.1:3000`, `http://localhost:5173`, and `http://127.0.0.1:5173` for login, logout, and web origins. After updating the realm template, run `python3 scripts/provision-dev-realm.py` to update an existing realm without replacing user identities. A Keycloak restart alone does not reimport existing clients. If an older realm rejects `127.0.0.1`, open `http://localhost:3000` until provisioning is applied.
