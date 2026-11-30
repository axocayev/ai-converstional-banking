CREATE TABLE deposit_liabilities (
 id UUID PRIMARY KEY, application_id UUID NOT NULL UNIQUE, customer_id UUID NOT NULL, owner_subject VARCHAR(255) NOT NULL,
 source_account_id UUID NOT NULL REFERENCES accounts(id), funding_operation_id UUID NOT NULL UNIQUE REFERENCES account_operations(id),
 principal NUMERIC(19,2) NOT NULL, currency VARCHAR(3) NOT NULL, opened_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT ck_deposit_liability_money CHECK(principal>0 AND currency='AZN')
);
CREATE TABLE deposit_liability_entries (
 id UUID PRIMARY KEY, operation_id UUID NOT NULL UNIQUE REFERENCES account_operations(id),liability_id UUID NOT NULL REFERENCES deposit_liabilities(id),
 direction VARCHAR(6) NOT NULL,amount NUMERIC(19,2) NOT NULL,currency VARCHAR(3) NOT NULL,
 booking_time TIMESTAMP WITH TIME ZONE NOT NULL,description VARCHAR(250) NOT NULL,
 CONSTRAINT ck_deposit_liability_credit CHECK(direction='CREDIT' AND amount>0 AND currency='AZN')
);
INSERT INTO deposit_liabilities(id,application_id,customer_id,owner_subject,source_account_id,funding_operation_id,principal,currency,opened_at)
 SELECT gen_random_uuid(),o.reference_id,a.customer_id,o.actor_subject,o.source_account_id,o.id,o.amount,o.currency,o.created_at
 FROM account_operations o JOIN accounts a ON a.id=o.source_account_id WHERE o.type='DEPOSIT_FUNDING' AND a.customer_id IS NOT NULL;
INSERT INTO deposit_liability_entries(id,operation_id,liability_id,direction,amount,currency,booking_time,description)
 SELECT gen_random_uuid(),l.funding_operation_id,l.id,'CREDIT',l.principal,l.currency,l.opened_at,o.description
 FROM deposit_liabilities l JOIN account_operations o ON o.id=l.funding_operation_id;
