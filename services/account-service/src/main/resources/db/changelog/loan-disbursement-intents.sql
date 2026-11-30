CREATE TABLE loan_disbursement_intents (
 operation_id UUID PRIMARY KEY, application_id UUID NOT NULL UNIQUE, idempotency_key VARCHAR(128) NOT NULL UNIQUE,
 request_hash VARCHAR(64) NOT NULL, caller VARCHAR(80) NOT NULL, actor_subject VARCHAR(255) NOT NULL,
 destination_account_id UUID NOT NULL, destination_customer_id UUID,
 amount NUMERIC(19,2) NOT NULL, currency VARCHAR(3) NOT NULL, description VARCHAR(250) NOT NULL,
 status VARCHAR(20) NOT NULL, error_status INTEGER, error_code VARCHAR(80), error_message VARCHAR(250),
 authorized_at TIMESTAMP WITH TIME ZONE NOT NULL, finalized_at TIMESTAMP WITH TIME ZONE,
 CONSTRAINT ck_loan_intent_state CHECK(status IN ('AUTHORIZED','POSTED','REJECTED')),
 CONSTRAINT ck_loan_intent_recipient CHECK(status='REJECTED' OR destination_customer_id IS NOT NULL),
 CONSTRAINT ck_loan_intent_money CHECK(amount>0 AND currency='AZN'),
 CONSTRAINT ck_loan_intent_final CHECK((status='AUTHORIZED' AND finalized_at IS NULL AND error_code IS NULL) OR
   (status='POSTED' AND finalized_at IS NOT NULL AND error_code IS NULL) OR
   (status='REJECTED' AND finalized_at IS NOT NULL AND error_status BETWEEN 400 AND 499 AND error_code IS NOT NULL))
);
