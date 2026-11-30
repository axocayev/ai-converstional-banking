ALTER TABLE cards ADD CONSTRAINT ck_card_synthetic_mask CHECK(masked_number ~ '^\*{4} \*{4} \*{4} [0-9]{4}$');
ALTER TABLE cards ADD CONSTRAINT ck_card_expiry_format CHECK(expiry ~ '^[0-9]{4}-(0[1-9]|1[0-2])$');
CREATE FUNCTION mb_card_audit_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 RAISE EXCEPTION 'Card audit records are immutable' USING ERRCODE='23514';
END $$;
CREATE TRIGGER card_audit_immutable BEFORE UPDATE OR DELETE ON card_audit FOR EACH ROW EXECUTE FUNCTION mb_card_audit_immutable();
CREATE FUNCTION mb_card_identity_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.id IS DISTINCT FROM OLD.id OR NEW.owner_subject IS DISTINCT FROM OLD.owner_subject
 OR NEW.customer_id IS DISTINCT FROM OLD.customer_id OR NEW.account_id IS DISTINCT FROM OLD.account_id
 OR NEW.product_id IS DISTINCT FROM OLD.product_id OR NEW.order_id IS DISTINCT FROM OLD.order_id
 OR NEW.masked_number IS DISTINCT FROM OLD.masked_number OR NEW.expiry IS DISTINCT FROM OLD.expiry
 OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
  RAISE EXCEPTION 'Issued card identity is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER card_identity_immutable BEFORE UPDATE ON cards FOR EACH ROW EXECUTE FUNCTION mb_card_identity_immutable();
