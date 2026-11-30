CREATE FUNCTION protect_ai_transfer() RETURNS trigger LANGUAGE plpgsql AS $body$
BEGIN
 IF NEW.id IS DISTINCT FROM OLD.id OR NEW.session_id IS DISTINCT FROM OLD.session_id
 OR NEW.actor_subject IS DISTINCT FROM OLD.actor_subject OR NEW.customer_id IS DISTINCT FROM OLD.customer_id
 OR NEW.source_account_id IS DISTINCT FROM OLD.source_account_id OR NEW.destination_account_id IS DISTINCT FROM OLD.destination_account_id
 OR NEW.amount IS DISTINCT FROM OLD.amount OR NEW.currency IS DISTINCT FROM OLD.currency
 OR NEW.reference IS DISTINCT FROM OLD.reference OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key
 OR NEW.expires_at IS DISTINCT FROM OLD.expires_at OR NEW.created_at IS DISTINCT FROM OLD.created_at
 OR NEW.preparation_key IS DISTINCT FROM OLD.preparation_key OR NEW.source_mask IS DISTINCT FROM OLD.source_mask
 OR NEW.destination_mask IS DISTINCT FROM OLD.destination_mask THEN
  RAISE EXCEPTION 'Pending transfer payload is immutable';
 END IF;
 IF OLD.transfer_id IS NOT NULL AND NEW.transfer_id IS DISTINCT FROM OLD.transfer_id
 OR OLD.operation_id IS NOT NULL AND NEW.operation_id IS DISTINCT FROM OLD.operation_id THEN
  RAISE EXCEPTION 'Transfer receipt identity is immutable';
 END IF;
 IF OLD.status IN ('COMPLETED','FAILED','CANCELLED','EXPIRED') AND NEW.status IS DISTINCT FROM OLD.status THEN
  RAISE EXCEPTION 'Transfer action outcome is final';
 END IF;
 IF OLD.status='PREPARED' AND NEW.status NOT IN ('PREPARED','PROCESSING','CANCELLED','EXPIRED')
 OR OLD.status IN ('PROCESSING','UNKNOWN') AND NEW.status NOT IN ('PROCESSING','UNKNOWN','COMPLETED','FAILED') THEN
  RAISE EXCEPTION 'Invalid transfer action transition';
 END IF;
 RETURN NEW;
END;
$body$;
CREATE TRIGGER ai_transfer_immutable BEFORE UPDATE ON ai_pending_transfers FOR EACH ROW EXECUTE FUNCTION protect_ai_transfer();
