CREATE TABLE ai_answer_verification (
  message_id UUID PRIMARY KEY REFERENCES ai_chat_messages(id) ON DELETE CASCADE,
  status VARCHAR(32) NOT NULL CHECK(status IN ('VERIFIED','NEEDS_CLARIFICATION','DENIED','UNAVAILABLE')),
  code VARCHAR(64) NOT NULL,
  attempts INTEGER NOT NULL CHECK(attempts BETWEEN 0 AND 2),
  document_id UUID,
  document_version INTEGER,
  page INTEGER,
  clause VARCHAR(64),
  evidence_checksum CHAR(64),
  verifier_version VARCHAR(32) NOT NULL DEFAULT 'extractive-v1',
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CHECK(status <> 'VERIFIED' OR (document_id IS NOT NULL AND document_version IS NOT NULL AND document_version > 0 AND evidence_checksum IS NOT NULL AND attempts >= 1))
);
CREATE TABLE ai_answer_feedback (
  message_id UUID PRIMARY KEY REFERENCES ai_answer_verification(message_id) ON DELETE CASCADE,
  helpful BOOLEAN NOT NULL,
  reason VARCHAR(32) CHECK(reason IN ('NOT_RELEVANT','INCORRECT','INCOMPLETE','OTHER')),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CHECK((helpful = TRUE AND reason IS NULL) OR (helpful = FALSE AND reason IS NOT NULL))
);
CREATE INDEX ai_answer_verification_outcomes ON ai_answer_verification(status,created_at);
