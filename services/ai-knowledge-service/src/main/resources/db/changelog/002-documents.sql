--liquibase formatted sql
--changeset minibank:ai-knowledge-002 dbms:postgresql
-- Extension installation belongs to the privileged deployment bootstrap, never the application role.
CREATE TABLE knowledge_documents (
  id UUID PRIMARY KEY,
  current_version INTEGER NOT NULL DEFAULT 0 CHECK(current_version >= 0)
);
CREATE TABLE knowledge_versions (
  document_id UUID NOT NULL REFERENCES knowledge_documents(id) ON DELETE CASCADE,
  version INTEGER NOT NULL CHECK(version > 0),
  title VARCHAR(200) NOT NULL,
  classification VARCHAR(16) NOT NULL CHECK(classification IN ('PUBLIC','CUSTOMER','STAFF','RESTRICTED')),
  effective_date DATE NOT NULL,
  required_permissions TEXT[] NOT NULL DEFAULT '{}',
  checksum CHAR(64) NOT NULL,
  model VARCHAR(200) NOT NULL,
  dimension INTEGER NOT NULL CHECK(dimension BETWEEN 1 AND 16000),
  chunk_count INTEGER NOT NULL CHECK(chunk_count BETWEEN 1 AND 600),
  created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(document_id,version), UNIQUE(document_id,version,dimension)
);
CREATE TABLE knowledge_chunks (
  document_id UUID NOT NULL,
  version INTEGER NOT NULL,
  ordinal INTEGER NOT NULL CHECK(ordinal >= 0),
  page INTEGER CHECK(page > 0),
  section VARCHAR(200) NOT NULL,
  content TEXT NOT NULL CHECK(length(content) BETWEEN 1 AND 1200),
  checksum CHAR(64) NOT NULL,
  embedding public.vector NOT NULL,
  dimension INTEGER NOT NULL,
  search_text TSVECTOR GENERATED ALWAYS AS (to_tsvector('simple',content)) STORED,
  PRIMARY KEY(document_id,version,ordinal),
  FOREIGN KEY(document_id,version,dimension) REFERENCES knowledge_versions(document_id,version,dimension) ON DELETE CASCADE,
  CHECK(public.vector_dims(embedding)=dimension)
);
CREATE INDEX knowledge_versions_access ON knowledge_versions(classification,model,dimension,effective_date);
CREATE INDEX knowledge_chunks_keywords ON knowledge_chunks USING GIN(search_text);
CREATE TABLE knowledge_audit (
  id UUID PRIMARY KEY,
  document_id UUID NOT NULL,
  version INTEGER NOT NULL,
  action VARCHAR(32) NOT NULL,
  actor_subject VARCHAR(255) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
-- No ANN index: exact cosine search is appropriate for the initial bounded corpus.
