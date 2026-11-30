# Internet Banking Frontend

React 19, TypeScript, Vite, Ant Design, React Router, TanStack Query, React Hook Form, and Zod power the customer workspace. The SPA uses Keycloak Authorization Code with PKCE; access and refresh tokens remain in memory.

## Run

From the repository root, start the infrastructure with `docker compose up -d --build`. Open `http://localhost:3000`. For local Vite development, run `cd frontend/internet-banking && npm ci && npm run dev`, then open `http://localhost:5173`. The Vite `/api` proxy targets `http://localhost:8080` unless `VITE_GATEWAY_URL` is set. `VITE_API_BASE_URL` defaults to `/api/v1`; set it to a reachable Gateway API prefix if the frontend is hosted separately. `VITE_KEYCLOAK_URL` defaults to `http://localhost:8180`. These are public endpoint settings, never secrets.

## Pages and request behavior

The customer workspace has routed overview, accounts and ledger, transfers, cards, loans, deposits, and profile pages. Data comes from Gateway APIs. The UI hides actions outside the granted role and permissions; the backend enforces every authorization decision. Transfer confirmation uses an idempotency key retained for retries of the same payload. A pending or unknown posting stays visible until confirmed. Card, loan, and deposit submissions also use stable keys. Browser refresh clears in-memory tokens and Keycloak restores the session through OIDC.

## Verify

Run `npm test` for auth/API unit tests and `npm run build` for TypeScript and production bundling. Install the Playwright browser once with `npx playwright install chromium`, then run `npm run test:e2e` for browser journeys against the running stack. Set `E2E_CUSTOMER_PASSWORD` from the private root `.env` and optionally `E2E_OPERATOR_PASSWORD`, `E2E_ADMIN_PASSWORD`, `E2E_CUSTOMER_USER` (default `demo`), `E2E_BASE_URL` (default `http://localhost:3000`), and `CHROME_PATH` (system Chrome path). The E2E suite skips authenticated journeys without a supplied password. It reads records and reviews forms without posting financial transactions.

### Staff portal (EPIC-10)

`/operator` provides scoped customer search and summaries, loan/card review, and read-only transfer/deposit status. `/admin` adds product and exact-user role/scope management. Run the local realm upgrade and sample assignment steps in [operator and admin documentation](../../docs/operator-admin.md). `KEYCLOAK_ADMIN_SERVICE_SECRET` stays in private `.env` and is used only by customer-service.
