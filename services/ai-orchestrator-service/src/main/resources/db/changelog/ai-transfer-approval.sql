ALTER TABLE ai_pending_transfers ADD COLUMN operation_id UUID;
ALTER TABLE ai_pending_transfers ADD COLUMN source_mask VARCHAR(32) NOT NULL DEFAULT '****';
ALTER TABLE ai_pending_transfers ADD COLUMN destination_mask VARCHAR(32) NOT NULL DEFAULT '****';
ALTER TABLE ai_pending_transfers ADD COLUMN receipt_reference VARCHAR(50);
ALTER TABLE ai_pending_transfers ADD COLUMN failure_code VARCHAR(80);
ALTER TABLE ai_pending_transfers ADD COLUMN lease_id UUID;
ALTER TABLE ai_pending_transfers ADD COLUMN lease_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE ai_pending_transfers ADD COLUMN preparation_key VARCHAR(64);
ALTER TABLE ai_pending_transfers ADD CONSTRAINT uq_ai_transfer_preparation UNIQUE(session_id,preparation_key);
ALTER TABLE ai_pending_transfers ADD CONSTRAINT uq_ai_transfer_receipt UNIQUE(transfer_id);
ALTER TABLE ai_pending_transfers ADD CONSTRAINT uq_ai_transfer_operation UNIQUE(operation_id);
ALTER TABLE ai_graph_sessions ADD COLUMN transfer_context TEXT NOT NULL DEFAULT '{}';
CREATE TABLE ai_transfer_action_audit (
 id UUID PRIMARY KEY, action_id UUID NOT NULL REFERENCES ai_pending_transfers(id),
 actor_subject VARCHAR(255) NOT NULL, outcome VARCHAR(32) NOT NULL, occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
