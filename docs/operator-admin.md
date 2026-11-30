# Operator and Admin Portal

The staff UI uses `/operator` and `/admin`. The gateway and each backend validate Keycloak JWT issuer, audience, signature, expiry, role, permission and scope. The UI only hides actions; backend policy is authoritative.

## Operator assignment

A BANK_OPERATOR token carries `assigned_customer_ids`, a Keycloak user attribute mapped into the access token. Without this claim, staff customer reads and decisions fail closed. `GET /api/v1/customers/search?q=demo&page=0&size=20` searches only assigned IDs; the query must have 2–80 characters and pages are limited to 50 rows. `GET /api/v1/customers/{id}`, `/api/v1/accounts/staff?customerId=...`, `/api/v1/transfers/staff?customerId=...`, and `/api/v1/deposits/staff?customerId=...` all check the same assignment. Loan and card review lists filter by assigned customer IDs; approval and rejection recheck the target ID. No staff endpoint returns an unrestricted customer collection.

## Decisions and product changes

The operator portal has loan and card queues, reasoned rejection, and confirmation before decisions. Existing loan/card decision audit rows record actor and result. Admin can use these capabilities and manage card, loan and deposit products through `GET/POST/PUT/PATCH /api/v1/{cards|loans|deposits}/products/manage`. Product names, money, rates and terms are validated; deactivation stops new applications without altering existing contracts. Each change writes a `staff_product_audit` row in its owning service database.

## User administration

The admin portal looks up an exact Keycloak username, then manages only `CUSTOMER`, `BANK_OPERATOR` and `ADMIN` realm roles. It can assign up to 100 existing customer UUIDs to an operator through `PUT /api/v1/users/{subject}/scope`. Self changes and `SERVICE` assignment are rejected. Customer-service calls Keycloak Admin API using the `minibank-admin-service` client credentials stored only in `KEYCLOAK_ADMIN_SERVICE_SECRET`; the browser never receives them. The Keycloak service account receives only `view-users` and `manage-users`. User changes are recorded in `staff_user_audit`. Changes take effect in newly issued user tokens.

## Local setup and checks

Run `python3 scripts/init-env.py --upgrade`, `python3 scripts/provision-dev-realm.py`, and `python3 scripts/seed-dev-customers.py` after starting Compose. Realm provisioning preserves existing user subjects. The sample seed assigns the demo operator only synthetic sample customers. Set Playwright `E2E_OPERATOR_PASSWORD` and `E2E_ADMIN_PASSWORD` from private `.env`, then run `npm run test:e2e` in `frontend/internet-banking`. The suite reviews records without making financial or approval decisions. Backend `StaffScopeTest` covers missing scope/permission and out-of-scope access.

## Bank document administration

Administrators with `knowledge:manage` permission can open **Bank documents** in `/admin` to upload PDF, DOCX, TXT and Markdown documents (up to 5 MiB). Enter the title, access classification, effective date and any additional reader permissions, choose the file, then select **Upload and publish**. Malware scanning and embedding must succeed before the document appears in the library.

The same tab provides replacement uploads, reindexing, version metadata/checksums, refresh and confirmed deletion of every version. Operators do not have this tab. See [AI-08 setup and document access rules](ai-knowledge-rag.md). The browser never receives an admin service secret; requests use the signed-in admin's bearer token.

The opt-in browser test is `e2e/admin-documents.spec.ts`. Run with the AI stack healthy, private `E2E_ADMIN_PASSWORD`/`E2E_OPERATOR_PASSWORD` and `E2E_AI_KNOWLEDGE_ENABLED=true`. It uploads, replaces, reindexes and deletes only a temporary synthetic document, tests client file validation and verifies operator denial. It blocks transfer posting and confirmation calls. The upload journey is skipped when the optional AI knowledge stack is not enabled.

Admin document UI verification: 28 frontend tests, the TypeScript/Vite production build and ESLint passed. The containerized live browser upload journey passed against real Keycloak, ClamAV, Ollama and PostgreSQL: client format rejection, a greater-than-1-MiB upload reaching backend validation, publication, replacement, reindex, three-version history, deletion and refresh. The temporary document was removed and transfer confirmation/posting requests were blocked. The frontend and customer-service permission projection were rebuilt and deployed. Nginx now allows a 6 MiB envelope and a 600-second read timeout specifically on knowledge routes.

The targeted operator browser check passed with the longer OIDC startup allowance: the document tab was absent and direct `/admin` access redirected to `/403`. After a temporary chat-service pause during resource-constrained testing, the service was restarted and authenticated conversation/session-message reads were verified through Gateway. All deployed services, including chat and ClamAV, were healthy at completion.
