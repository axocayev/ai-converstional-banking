ALTER TABLE deposits RENAME TO legacy_deposit_requests;
CREATE TABLE deposit_products (
 id UUID PRIMARY KEY,name VARCHAR(100) NOT NULL UNIQUE,annual_interest_rate NUMERIC(7,4) NOT NULL,
 min_amount NUMERIC(19,2) NOT NULL,term_months INTEGER NOT NULL,active BOOLEAN NOT NULL,
 CONSTRAINT ck_deposit_product CHECK(annual_interest_rate>=0 AND min_amount>0 AND term_months BETWEEN 1 AND 120)
);
INSERT INTO deposit_products(id,name,annual_interest_rate,min_amount,term_months,active) VALUES
 ('11111111-0000-4000-8000-000000000001','Standard Deposit',6.0000,100.00,6,true),
 ('11111111-0000-4000-8000-000000000002','Premium Deposit',8.0000,1000.00,12,true);
CREATE TABLE deposit_applications (
 id UUID PRIMARY KEY,owner_subject VARCHAR(255) NOT NULL,customer_id UUID NOT NULL,source_account_id UUID NOT NULL,
 product_id UUID NOT NULL REFERENCES deposit_products(id),amount NUMERIC(19,2) NOT NULL,annual_interest_rate NUMERIC(7,4) NOT NULL,
 term_months INTEGER NOT NULL,expected_maturity_balance NUMERIC(19,2) NOT NULL,status VARCHAR(20) NOT NULL,
 idempotency_key VARCHAR(128) NOT NULL,operation_id UUID NOT NULL UNIQUE,liability_id UUID UNIQUE,deposit_account_id UUID UNIQUE,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL,updated_at TIMESTAMP WITH TIME ZONE NOT NULL,funded_at TIMESTAMP WITH TIME ZONE,
 activated_at TIMESTAMP WITH TIME ZONE,error_code VARCHAR(80),next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
 UNIQUE(owner_subject,idempotency_key),CONSTRAINT ck_deposit_application_status CHECK(status IN ('REQUESTED','FUNDED','FAILED')),
 CONSTRAINT ck_deposit_application_money CHECK(amount>0 AND annual_interest_rate>=0 AND term_months BETWEEN 1 AND 120 AND expected_maturity_balance>=amount),
 CONSTRAINT ck_deposit_application_funded CHECK(status<>'FUNDED' OR (funded_at IS NOT NULL AND liability_id IS NOT NULL))
);
CREATE INDEX idx_deposit_app_owner ON deposit_applications(customer_id,created_at DESC);
CREATE INDEX idx_deposit_app_retry ON deposit_applications(status,next_attempt_at);
CREATE TABLE deposit_accounts (
 id UUID PRIMARY KEY,customer_id UUID NOT NULL,application_id UUID NOT NULL UNIQUE REFERENCES deposit_applications(id),
 principal NUMERIC(19,2) NOT NULL,annual_interest_rate NUMERIC(7,4) NOT NULL,opening_date DATE NOT NULL,maturity_date DATE NOT NULL,
 expected_maturity_balance NUMERIC(19,2) NOT NULL,status VARCHAR(20) NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT ck_deposit_account_status CHECK(status IN ('ACTIVE','MATURED')),
 CONSTRAINT ck_deposit_account_money CHECK(principal>0 AND expected_maturity_balance>=principal AND maturity_date>opening_date)
);
CREATE INDEX idx_deposit_account_owner ON deposit_accounts(customer_id,created_at DESC);
CREATE TABLE deposit_outbox (
 id UUID PRIMARY KEY,application_id UUID NOT NULL UNIQUE REFERENCES deposit_applications(id),event_type VARCHAR(40) NOT NULL,
 payload TEXT NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL,published_at TIMESTAMP WITH TIME ZONE,
 attempts INTEGER NOT NULL DEFAULT 0,next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL
);
