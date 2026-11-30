CREATE TABLE staff_product_audit (
 id UUID PRIMARY KEY, product_id UUID NOT NULL, actor_subject VARCHAR(255) NOT NULL,
 action VARCHAR(24) NOT NULL, occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_staff_product_audit_product ON staff_product_audit(product_id,occurred_at);
