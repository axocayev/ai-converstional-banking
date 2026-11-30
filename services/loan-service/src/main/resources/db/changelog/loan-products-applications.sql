CREATE TABLE loan_products (
 id UUID PRIMARY KEY,name VARCHAR(80) NOT NULL UNIQUE,annual_interest_rate NUMERIC(9,4) NOT NULL,
 min_amount NUMERIC(19,2) NOT NULL,max_amount NUMERIC(19,2) NOT NULL,
 min_term_months INTEGER NOT NULL,max_term_months INTEGER NOT NULL,active BOOLEAN NOT NULL,
 CONSTRAINT ck_loan_product_rate CHECK(annual_interest_rate BETWEEN 0 AND 100),
 CONSTRAINT ck_loan_product_amount CHECK(min_amount>0 AND max_amount>=min_amount),
 CONSTRAINT ck_loan_product_term CHECK(min_term_months>=1 AND max_term_months<=360 AND max_term_months>=min_term_months)
);
INSERT INTO loan_products(id,name,annual_interest_rate,min_amount,max_amount,min_term_months,max_term_months,active) VALUES
 ('70000000-0000-4000-8000-000000000001','Personal Loan',12.0000,100.00,100000.00,6,60,TRUE),
 ('70000000-0000-4000-8000-000000000002','Express Loan',18.0000,50.00,5000.00,3,24,TRUE);
CREATE TABLE loan_submission_locks(owner_subject VARCHAR(255) PRIMARY KEY);
CREATE TABLE loan_applications (
 id UUID PRIMARY KEY,owner_subject VARCHAR(255) NOT NULL,customer_id UUID NOT NULL,product_id UUID NOT NULL REFERENCES loan_products(id),
 disbursement_account_id UUID NOT NULL,amount NUMERIC(19,2) NOT NULL,term_months INTEGER NOT NULL,
 annual_interest_rate NUMERIC(9,4) NOT NULL,monthly_payment NUMERIC(19,2) NOT NULL,status VARCHAR(20) NOT NULL,
 idempotency_key VARCHAR(128) NOT NULL,operation_id UUID NOT NULL UNIQUE,created_at TIMESTAMP WITH TIME ZONE NOT NULL,updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 decided_at TIMESTAMP WITH TIME ZONE,decided_by VARCHAR(255),rejection_reason VARCHAR(250),disbursement_status VARCHAR(20) NOT NULL,
 failure_code VARCHAR(80),failure_http_status INTEGER,next_attempt_at TIMESTAMP WITH TIME ZONE,lease_id UUID,lease_until TIMESTAMP WITH TIME ZONE,
 attempts INTEGER NOT NULL DEFAULT 0,version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT uq_loan_application_key UNIQUE(owner_subject,idempotency_key),
 CONSTRAINT uq_loan_application_customer UNIQUE(id,customer_id,owner_subject),
 CONSTRAINT ck_loan_application_terms CHECK(amount>0 AND term_months BETWEEN 1 AND 360 AND annual_interest_rate BETWEEN 0 AND 100 AND monthly_payment>=0),
 CONSTRAINT ck_loan_application_status CHECK(status IN ('SUBMITTED','APPROVED','REJECTED','DISBURSED')),
 CONSTRAINT ck_loan_application_decision CHECK((status='SUBMITTED' AND decided_at IS NULL AND decided_by IS NULL AND rejection_reason IS NULL) OR (status IN ('APPROVED','DISBURSED') AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND rejection_reason IS NULL) OR (status='REJECTED' AND decided_at IS NOT NULL AND decided_by IS NOT NULL AND rejection_reason IS NOT NULL)),
 CONSTRAINT ck_loan_disbursement_status CHECK((status IN ('SUBMITTED','REJECTED') AND disbursement_status='NOT_STARTED' AND next_attempt_at IS NULL) OR
 (status='APPROVED' AND disbursement_status='PENDING' AND next_attempt_at IS NOT NULL) OR
 (status='APPROVED' AND disbursement_status='FAILED' AND next_attempt_at IS NULL AND failure_code IS NOT NULL AND failure_http_status BETWEEN 400 AND 499) OR
 (status='DISBURSED' AND disbursement_status='COMPLETED' AND next_attempt_at IS NULL AND failure_code IS NULL))
);
CREATE INDEX idx_loan_app_customer ON loan_applications(owner_subject,customer_id,created_at);
CREATE INDEX idx_loan_app_review ON loan_applications(status,created_at);
CREATE INDEX idx_loan_app_reconcile ON loan_applications(status,disbursement_status,next_attempt_at,lease_until);
CREATE TABLE loans (
 id UUID PRIMARY KEY,application_id UUID NOT NULL UNIQUE,owner_subject VARCHAR(255) NOT NULL,customer_id UUID NOT NULL,
 principal NUMERIC(19,2) NOT NULL,annual_interest_rate NUMERIC(9,4) NOT NULL,remaining_principal NUMERIC(19,2) NOT NULL,
 status VARCHAR(20) NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT fk_loan_application_identity FOREIGN KEY(application_id,customer_id,owner_subject) REFERENCES loan_applications(id,customer_id,owner_subject),
 CONSTRAINT ck_loan_balance CHECK(principal>0 AND remaining_principal>=0 AND remaining_principal<=principal AND annual_interest_rate BETWEEN 0 AND 100),
 CONSTRAINT ck_loan_status CHECK(status='ACTIVE')
);
CREATE INDEX idx_active_loans_owner ON loans(owner_subject,customer_id,created_at);
CREATE TABLE loan_decision_audit (
 id UUID PRIMARY KEY,application_id UUID NOT NULL REFERENCES loan_applications(id),action VARCHAR(30) NOT NULL,actor_subject VARCHAR(255) NOT NULL,
 reason VARCHAR(250),created_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT ck_loan_audit_action CHECK(action IN ('SUBMITTED','APPROVED','REJECTED','DISBURSED','DISBURSEMENT_FAILED')),
 CONSTRAINT uq_loan_audit_action UNIQUE(application_id,action)
);
CREATE INDEX idx_loan_audit_created ON loan_decision_audit(application_id,created_at);
