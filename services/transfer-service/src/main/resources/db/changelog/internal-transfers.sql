CREATE TABLE transfer_request_locks(owner_subject VARCHAR(255) PRIMARY KEY);
ALTER TABLE transfers ADD COLUMN idempotency_key VARCHAR(128);
ALTER TABLE transfers ADD COLUMN reference VARCHAR(50);
ALTER TABLE transfers ADD COLUMN operation_id UUID;
ALTER TABLE transfers ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE transfers ADD COLUMN completed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE transfers ADD COLUMN failed_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE transfers ADD COLUMN failure_code VARCHAR(80);
ALTER TABLE transfers ADD COLUMN failure_http_status INTEGER;
ALTER TABLE transfers ADD COLUMN next_attempt_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE transfers ADD COLUMN lease_id UUID;
ALTER TABLE transfers ADD COLUMN lease_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE transfers ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE transfers ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
-- Earlier epics recorded requests without authorization or monetary execution. Never execute them on upgrade.
UPDATE transfers SET idempotency_key='legacy:' || CAST(id AS VARCHAR(36)), reference='MBT-' || CAST(id AS VARCHAR(36)),
 operation_id=id, updated_at=created_at, status='FAILED', failed_at=CURRENT_TIMESTAMP, failure_code='LEGACY_NOT_POSTED',failure_http_status=409;
ALTER TABLE transfers ALTER COLUMN idempotency_key SET NOT NULL;
ALTER TABLE transfers ALTER COLUMN reference SET NOT NULL;
ALTER TABLE transfers ALTER COLUMN operation_id SET NOT NULL;
ALTER TABLE transfers ALTER COLUMN updated_at SET NOT NULL;
ALTER TABLE transfers ADD CONSTRAINT uq_transfer_key UNIQUE(owner_subject,idempotency_key);
ALTER TABLE transfers ADD CONSTRAINT uq_transfer_operation UNIQUE(operation_id);
ALTER TABLE transfers ADD CONSTRAINT uq_transfer_reference UNIQUE(reference);
ALTER TABLE transfers ADD CONSTRAINT ck_transfer_state CHECK(status IN ('PENDING','COMPLETED','FAILED'));
ALTER TABLE transfers ADD CONSTRAINT ck_transfer_money CHECK(COALESCE(failure_code,'')='LEGACY_NOT_POSTED' OR (amount>0 AND currency='AZN' AND source_account_id<>destination_account_id));
ALTER TABLE transfers ADD CONSTRAINT ck_transfer_final CHECK(
 (status='PENDING' AND completed_at IS NULL AND failed_at IS NULL AND next_attempt_at IS NOT NULL) OR
 (status='COMPLETED' AND completed_at IS NOT NULL AND failed_at IS NULL AND failure_code IS NULL AND next_attempt_at IS NULL) OR
 (status='FAILED' AND completed_at IS NULL AND failed_at IS NOT NULL AND failure_code IS NOT NULL AND failure_http_status BETWEEN 400 AND 499 AND next_attempt_at IS NULL));
CREATE INDEX idx_transfer_pending ON transfers(status,next_attempt_at,lease_until);
CREATE TABLE transfer_outbox (
 id UUID PRIMARY KEY, aggregate_id UUID NOT NULL UNIQUE REFERENCES transfers(id), payload VARCHAR(8000) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
 published_at TIMESTAMP WITH TIME ZONE,attempts INTEGER NOT NULL DEFAULT 0,last_error VARCHAR(250),correlation_id VARCHAR(64),
 CONSTRAINT ck_transfer_event_attempts CHECK(attempts>=0)
);
CREATE INDEX idx_transfer_outbox_pending ON transfer_outbox(published_at,next_attempt_at,created_at);
