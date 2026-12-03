CREATE TABLE ai_memory_profiles (
  authenticated_subject VARCHAR(255) NOT NULL,
  customer_id UUID NOT NULL,
  short_term BOOLEAN NOT NULL DEFAULT TRUE,
  long_term BOOLEAN NOT NULL DEFAULT TRUE,
  semantic BOOLEAN NOT NULL DEFAULT TRUE,
  episodic BOOLEAN NOT NULL DEFAULT TRUE,
  preferred_account_id UUID,
  preferred_language VARCHAR(2),
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(authenticated_subject,customer_id)
);
CREATE TABLE ai_memory_facts (
  id UUID PRIMARY KEY,
  authenticated_subject VARCHAR(255) NOT NULL,
  customer_id UUID NOT NULL,
  content VARCHAR(300) NOT NULL,
  embedding TEXT,
  embedding_model VARCHAR(200),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(authenticated_subject,customer_id,content)
);
CREATE TABLE ai_memory_episodes (
  session_id UUID PRIMARY KEY REFERENCES ai_graph_sessions(id) ON DELETE CASCADE,
  authenticated_subject VARCHAR(255) NOT NULL,
  customer_id UUID NOT NULL,
  topics VARCHAR(200) NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX ai_memory_episodes_owner ON ai_memory_episodes(authenticated_subject,customer_id,updated_at);
