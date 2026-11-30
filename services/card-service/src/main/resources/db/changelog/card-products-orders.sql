CREATE TABLE card_products (
 id UUID PRIMARY KEY, name VARCHAR(80) NOT NULL UNIQUE, type VARCHAR(20) NOT NULL,
 currency VARCHAR(3) NOT NULL, annual_fee NUMERIC(19,2) NOT NULL, active BOOLEAN NOT NULL,
 CONSTRAINT ck_card_product_type CHECK(type='DEBIT'),
 CONSTRAINT ck_card_product_currency CHECK(currency='AZN'),
 CONSTRAINT ck_card_product_fee CHECK(annual_fee>=0)
);
INSERT INTO card_products(id,name,type,currency,annual_fee,active) VALUES
 ('50000000-0000-4000-8000-000000000001','Standard Debit','DEBIT','AZN',0.00,TRUE),
 ('50000000-0000-4000-8000-000000000002','Premium Debit','DEBIT','AZN',30.00,TRUE);
CREATE TABLE card_orders (
 id UUID PRIMARY KEY, owner_subject VARCHAR(255) NOT NULL, customer_id UUID,
 account_id UUID NOT NULL, product_id UUID NOT NULL REFERENCES card_products(id),
 idempotency_key VARCHAR(128) NOT NULL, status VARCHAR(20) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 created_by VARCHAR(255) NOT NULL, reviewed_at TIMESTAMP WITH TIME ZONE, reviewed_by VARCHAR(255),
 rejection_reason VARCHAR(250), version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT uq_card_order_key UNIQUE(owner_subject,idempotency_key),
 CONSTRAINT uq_card_order_identity UNIQUE(id,customer_id,account_id,product_id),
 CONSTRAINT ck_card_order_status CHECK(status IN ('REQUESTED','APPROVED','REJECTED','ISSUED')),
 CONSTRAINT ck_card_order_review CHECK((status='REQUESTED' AND reviewed_at IS NULL AND reviewed_by IS NULL) OR (status<>'REQUESTED' AND reviewed_at IS NOT NULL AND reviewed_by IS NOT NULL)),
 CONSTRAINT ck_card_order_rejection CHECK((status='REJECTED' AND rejection_reason IS NOT NULL) OR (status<>'REJECTED' AND rejection_reason IS NULL))
);
CREATE INDEX idx_card_orders_owner ON card_orders(owner_subject,customer_id,created_at);
CREATE INDEX idx_card_orders_review ON card_orders(status,created_at);
-- Preserve old request IDs and ownership; no unapproved legacy request becomes an issued card.
INSERT INTO card_orders(id,owner_subject,customer_id,account_id,product_id,idempotency_key,status,created_at,updated_at,created_by,version)
 SELECT id,owner_subject,customer_id,account_id,CAST('50000000-0000-4000-8000-000000000001' AS UUID),
 'legacy:' || CAST(id AS VARCHAR(36)),'REQUESTED',created_at,created_at,owner_subject,0 FROM legacy_card_requests;
CREATE TABLE cards (
 id UUID PRIMARY KEY, owner_subject VARCHAR(255) NOT NULL, customer_id UUID NOT NULL,
 account_id UUID NOT NULL, product_id UUID NOT NULL REFERENCES card_products(id), order_id UUID NOT NULL UNIQUE,
 masked_number VARCHAR(19) NOT NULL, expiry VARCHAR(7) NOT NULL, status VARCHAR(20) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 activated_at TIMESTAMP WITH TIME ZONE, version BIGINT NOT NULL DEFAULT 0,
 CONSTRAINT fk_card_order_identity FOREIGN KEY(order_id,customer_id,account_id,product_id) REFERENCES card_orders(id,customer_id,account_id,product_id),
 CONSTRAINT ck_card_status CHECK(status IN ('INACTIVE','ACTIVE','BLOCKED')),
 CONSTRAINT ck_card_mask CHECK(masked_number LIKE '**** **** **** ____' AND LENGTH(masked_number)=19),
 CONSTRAINT ck_card_expiry CHECK(LENGTH(expiry)=7)
);
CREATE INDEX idx_cards_new_owner ON cards(owner_subject,customer_id,created_at);
CREATE TABLE card_audit (
 id UUID PRIMARY KEY, order_id UUID NOT NULL REFERENCES card_orders(id), card_id UUID REFERENCES cards(id),
 action VARCHAR(20) NOT NULL, actor VARCHAR(255) NOT NULL, reason VARCHAR(250), occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
 CONSTRAINT ck_card_audit_action CHECK(action IN ('REQUESTED','APPROVED','REJECTED','ISSUED','ACTIVATED'))
);
CREATE INDEX idx_card_audit_order ON card_audit(order_id,occurred_at);
INSERT INTO card_audit(id,order_id,action,actor,reason,occurred_at)
 SELECT id,id,'REQUESTED',owner_subject,'Migrated legacy card request',created_at FROM card_orders;
CREATE TABLE card_outbox (
 id UUID PRIMARY KEY, aggregate_id UUID NOT NULL REFERENCES card_orders(id), event_index INTEGER NOT NULL,
 event_type VARCHAR(40) NOT NULL, routing_key VARCHAR(80) NOT NULL, payload VARCHAR(8000) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
 published_at TIMESTAMP WITH TIME ZONE, attempts INTEGER NOT NULL DEFAULT 0,
 last_error VARCHAR(250), correlation_id VARCHAR(64),
 CONSTRAINT uq_card_outbox_event UNIQUE(aggregate_id,event_index),
 CONSTRAINT ck_card_outbox_type CHECK((event_index=1 AND event_type='CardOrdered') OR (event_index=2 AND event_type='CardIssued')),
 CONSTRAINT ck_card_outbox_attempts CHECK(attempts>=0)
);
CREATE INDEX idx_card_outbox_pending ON card_outbox(published_at,next_attempt_at,created_at);
