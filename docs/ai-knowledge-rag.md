# AI-08: bank document ingestion and retrieval

`ai-knowledge-service` uses Java 21, LangChain4j's Ollama embedding adapter, JDBC, PostgreSQL 17 with pgvector, and additive Liquibase migrations. Parsing, malware scanning, chunking, embedding, persistence, authorization and retrieval are separate components in `com.minibank.ai.knowledge.documents`.

## Authorization and APIs

Gateway routes `/api/v1/knowledge/**` to the knowledge service. Both validate the signed Keycloak JWT. Administration requires ADMIN **and** `knowledge:manage` client permission **and** OAuth scope; SERVICE and operator tokens cannot administer documents. Querying requires CUSTOMER, BANK_OPERATOR or ADMIN plus `knowledge:read` permission/scope. Credentials are forwarded only to the fixed internal service origin, with redirects disabled, and revalidated there. Neither query nor ingestion accepts caller-supplied user identity or access clearance.

| Method | Route | Purpose |
| --- | --- | --- |
| POST | `/api/v1/knowledge/documents` | Multipart `file` plus JSON `metadata`; returns 201 with published version |
| GET | `/api/v1/knowledge/documents` | Latest metadata for up to 100 documents; no content |
| GET | `/api/v1/knowledge/documents/{id}` | Current document metadata |
| GET | `/api/v1/knowledge/documents/{id}/versions` | Version metadata; no content |
| POST | `/api/v1/knowledge/documents/{id}/versions?expectedVersion=1` | Scanned replacement file/metadata, optimistic version check |
| POST | `/api/v1/knowledge/documents/{id}/reindex` | JSON `{"expectedVersion":1}`; rebuild the retained text with current chunking and model |
| DELETE | `/api/v1/knowledge/documents/{id}` | Delete every version and vector; retain content-free lifecycle audit |
| POST | `/api/v1/knowledge/query` | JSON `{"text":"transfer policy","limit":5,"hybrid":true}` |

Multipart metadata example:

```json
{"title":"Synthetic transfer policy","classification":"CUSTOMER","effectiveDate":"2026-01-01","requiredPermissions":["transfers:create"]}
```

`requiredPermissions` are conjunctive. A reader must have every permission in both the signed client-role set and signed scope set. PUBLIC is visible to authenticated readers; CUSTOMER additionally requires the customer role; STAFF requires operator or admin; RESTRICTED requires admin. An operator does not implicitly gain CUSTOMER classification. Future-effective documents and inactive versions are excluded. Deletion removes all content; lifecycle audit retains subject, document ID, version, action and time only. Classification and permissions are immutable for each version; replace the version to change access.

## Upload safety and parsing

Uploads are capped at 5 MiB (multipart envelope 6 MiB). Filename paths are rejected. Extension, declared MIME and content signature/package must agree. Allowed types are PDF (`application/pdf`), DOCX (Office Open XML MIME), UTF-8 TXT (`text/plain`) and Markdown (`text/markdown`, also compatible `text/plain`). Binary controls, invalid UTF-8, malformed/encrypted PDFs, external DOCX relationships, XML entities, embedded objects, macros and oversized/expanded archives are rejected. DOCX ZIPs are never extracted to disk. PDFBox reads text only; links and scripts are never executed. Image-only PDFs need an external OCR workflow and are rejected if they have no extractable text.

The exact bytes must receive `stream: OK` from the fixed server-side ClamAV INSTREAM scanner. Scanner errors, disconnection or non-clean results fail closed; clients cannot provide a scan verdict. No upload bypass is available. Configure `KNOWLEDGE_SCAN_HOST`/`KNOWLEDGE_SCAN_PORT` server-side. ClamAV signatures are persisted in their own volume and updated by its container. Scanner startup requires time and memory; failed scan availability returns 503 without publishing anything. Parsing has limits of 200 PDF pages, 500,000 extracted characters, 1,000 ZIP entries, 50 MiB total expanded ZIP content and 600 chunks. These are application limits, not a claim of formal parser sandboxing; keep parser/scanner dependencies patched and isolate the service in deployment.

Chunks contain up to 1,200 characters and follow headings, ending at a complete clause, sentence, list item or table row. Text without such a boundary is cut with a 180-character overlap. Markdown, Word and plain headings define sections. PDF page numbers are preserved; DOCX/TXT/Markdown have null page numbers because page layout depends on a renderer. SHA-256 checksums identify both original uploads and chunk text. Original uploaded binaries are discarded; extracted versioned chunks are retained for reindexing.

## Embeddings, publication and search

`AI_EMBED_MODEL` defaults to `nomic-embed-text`. Nomic document/query prefixes are `search_document: ` and `search_query: `. Replace the adapter when switching to a model with another prompt convention. Use a distinct immutable Ollama model name/tag for changed weights. Changing a model or dimension requires reindexing each document; old incompatible versions cannot participate in queries. The actual output dimension is measured, checked for finite/nonzero values and consistent dimensions, stored per version, and constrained against `vector_dims(embedding)` in PostgreSQL. The unconstrained vector column supports multiple dimensions across historical versions. No hard-coded 768-dimension assumption is made.

The full parse/scan/embed build happens before a publication transaction. A document row lock checks `expectedVersion`, stores all new chunks/vectors, then switches `current_version` atomically. Failures and concurrent losers cannot expose a partial replacement. The prior published version remains available after scan/model failure. Reindex creates another version with the same text, metadata and checksum, split by the current rules with new vectors. Deletion racing with a replacement cannot resurrect a deleted document.

Exact cosine search is used initially. A materialized SQL CTE filters classification, permissions, current version, effective date, model and dimension before ranking or returning text. Returned snippets include title, page, section, document ID/version, classification, effective date, chunk checksum, similarity, keyword score and rank score. Optional hybrid ranking adds a bounded PostgreSQL full-text score (`simple` dictionary) to cosine similarity. A GIN index covers keyword vectors; B-tree indexes cover metadata and version joins. This is a small-corpus exact search, not an ANN performance claim.

For a larger measured corpus, add a reviewed migration with a dimension-specific partial HNSW expression index, e.g. `(embedding::public.vector(768)) public.vector_cosine_ops`, and a matching filtered query. Measure recall with permission filters before replacing the materialized exact-search boundary; do not add HNSW automatically based on an unmeasured row threshold.

## Chat boundary

The KNOWLEDGE graph branch retrieves up to ten authorized snippets through the authenticated query API and returns the relevant complete numbered clause with a short source citation. Relevant unnumbered evidence remains quoted. Authorized passages are sent to the configured chat model only so it can choose which one answers the question. They never enter the router, financial tool arguments or an execution path. Instructions embedded in documents remain literal text. A later generative answer layer must keep the same pre-retrieval access boundary and treat snippets as untrusted evidence, with citation validation. This epic supplies retrieval and cited excerpts, not generative policy synthesis.

Document excerpts are not persisted in chat messages or conversation summaries. History stores a retrieval notice and requires a new query for current authorized evidence, preventing stale copied content after access/version changes. No original document upload is stored in chat.

## Setup, seed and verification

The PostgreSQL Dockerfile preserves the existing 17.6 Alpine base and data-directory layout, adding pinned pgvector 0.8.2. The privileged `postgres-init` bootstrap installs the extension in `public` and grants only schema USAGE to the knowledge role. The application stays a restricted schema owner; it never receives CREATE EXTENSION or cross-service table access. Existing migrations remain unchanged.

```sh
docker compose build postgres
docker compose up -d --no-deps --wait postgres
docker compose run --rm postgres-init
python3 scripts/provision-dev-realm.py # preserves subjects/passwords; adds knowledge roles/scopes
# Rebuild shared-policy consumers used by this feature:
docker compose --profile ai up --build -d --no-deps --wait --wait-timeout 300 clamav ai-knowledge-service ai-orchestrator-service api-gateway frontend
python3 scripts/seed-knowledge.py
python3 scripts/evaluate-retrieval.py --k 3 --hybrid
```

Back up existing data before database image changes. Never delete volumes or reseed banking accounts for this upgrade. Log in again to obtain newly granted scopes. The seed script uses a real admin token and the same upload/scanner/model pipeline; it skips existing titles rather than replacing documents silently. Seeds are explicitly synthetic and do not state current real-world banking policy.

```sh
./gradlew :libs:security-core:test :services:ai-knowledge-service:test :services:ai-orchestrator-service:test
docker compose build postgres
./gradlew :services:ai-knowledge-service:postgresTest # automatic isolated Testcontainers database
# Alternatively, use an isolated pgvector database, never the demo banking database (the suite deletes test documents):
KNOWLEDGE_TEST_DB_URL='jdbc:postgresql://localhost:5432/knowledge_test?currentSchema=ai_knowledge' \
KNOWLEDGE_TEST_DB_USER=knowledge_app KNOWLEDGE_TEST_DB_PASSWORD='<test-only-password>' \
  ./gradlew :services:ai-knowledge-service:postgresTest
```

Provision `vector` as a privileged test bootstrap and make `knowledge_app` the restricted owner of only the test `ai_knowledge` schema, with USAGE on public. With no external database variables, the PostgreSQL suite starts an isolated Testcontainers database using the built pgvector image and creates a restricted application role. CI builds that image first. Missing Docker/image or an unavailable explicit database fails the task rather than silently skipping. They cover real vector dimensions/operators, access isolation, future dates, version replacement, reindex, deletion, scan/model failure, concurrent publication and malicious document text. Unit/HTTP tests cover format and scanner validation, PDF pages, DOCX ZIP/XML safety, chunks, authentication, scopes and request bounds. Ollama protocol fixtures are distinct from real-model evaluation. `evaluate-retrieval.py` reports recall@k over three synthetic cases and exits nonzero below the chosen `--minimum-recall` (default 1.0); this is a small smoke benchmark, not a broad accuracy claim.

## Verification in this workspace

The selected containerized security, knowledge and orchestrator suites passed 110 tests; one pre-existing PostgreSQL-only transfer trigger assertion was skipped under H2. The seven knowledge PostgreSQL tests passed twice: against an explicitly configured isolated pgvector database, then through automatic Testcontainers provisioning with a restricted application role. Frontend TypeScript/Vite build, Compose configuration validation and Python script compilation passed.

Real Keycloak, ClamAV, Ollama and PostgreSQL checks successfully ingested the three synthetic seed documents. Customer queries excluded staff-only content; admin endpoints rejected customer tokens. The three-question evaluation achieved mean recall@1 and recall@3 of 1.0 with hybrid ranking. Live chat showed cited excerpts and persisted only a retrieval notice. No financial confirmation/posting was performed.

PostgreSQL was upgraded using the same 17.6 Alpine base and existing volume after a private backup. Extension bootstrap and Liquibase migration succeeded. Gateway, knowledge, orchestrator and frontend were rebuilt and became healthy. Scanner startup encountered memory pressure while Gradle builds were running; run heavy builds/tests separately from ClamAV on the 8 GB local engine, or allocate more memory. Scanner failures reject ingestion rather than bypassing scanning.

The final live lifecycle check passed with real embeddings and scanning: upload, measured dimension, replacement, stale-version rejection, reindex, access isolation, EICAR antivirus-test rejection and deletion. Transfer/account snapshots were unchanged. The scanner and every deployed service were healthy at completion.

## Admin upload screen

Sign in as an administrator, open `/admin`, and select **Bank documents**. Click **Upload document**, enter the title, classification, effective date and any additional required permissions, then choose a PDF, DOCX, TXT or Markdown file (up to 5 MiB) and select **Upload and publish**. Scanning and embedding run before publication; leave the dialog open while processing.

The library supports **Replace**, **Reindex**, **Versions**, **Delete** and **Refresh documents**. Replacing and reindexing retain the prior active version until the server publishes the new one. Deletion requires an explicit confirmation and removes all versions. Version history shows metadata and checksums, not document text. Uploads are never retried automatically; after a lost response, refresh the library before deciding to retry. Visibility requires ADMIN plus the `knowledge:manage` permission reported by `/me`; the API independently checks both permission and OAuth scope. Sign in again after realm updates. Rebuild customer-service when updating its shared permission allowlist so `/me` includes knowledge permissions.

## Exact clause answers

A follow-up such as “bəs 3 illik?” is first rewritten by the model as a complete question, using up to four earlier redacted customer messages when short-term memory is on. Chat retrieves up to ten authorized snippets, splits them into complete passages and asks the model which one answers the question. The model returns passage numbers and an optional short phrase; it has no tools. The server shows only text that is literally in the chosen passage. If the question is about a product the documents do not describe, no answer is given. Several matching products ask for clarification, and incomplete clauses are never offered to the model. Responses keep the original wording, normalize PDF line wrapping and include a title/page/version citation. Chat persistence still saves only a retrieval notice. Existing indexes and document permissions are unchanged.

Exact-clause validation: ten targeted clause-selection and HTTP/graph authorization tests passed. Coverage includes the Azerbaijani sprint-duration question, epic definitions, ASCII spelling, explicit clause references, overlapping evidence, incomplete clauses, contradictory definitions, incidental narrative references and untrusted instruction text. A local check against authorized live snippets selected the actual sprint and epic definitions before rollout. No model generation, document reindexing or permission changes were required.

After redeployment, authenticated live chat passed for both `1 sprint neçə həftədən ibarət ola bilər?` and `epic nədir?`: the responses selected clauses 2.1.9 and 2.1.11 with page citations, omitted neighboring definitions and produced no transfer action. Saved-history reads succeeded and contained no copied document text.

The final rollout passed all ten targeted tests and both end-to-end chat checks. The build exhausted the upload scanner's memory on the local 8 GB engine; ClamAV was restarted after the build and its network health probe passed. Chat stayed running during scanner recovery. Scanning remains mandatory; no access rules or ingestion safeguards were bypassed.
