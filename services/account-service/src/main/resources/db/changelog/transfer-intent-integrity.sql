CREATE FUNCTION mb_transfer_intent_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Transfer authorizations cannot be deleted' USING ERRCODE='23514'; END IF;
 IF NEW.operation_id IS DISTINCT FROM OLD.operation_id OR NEW.transfer_id IS DISTINCT FROM OLD.transfer_id
 OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key OR NEW.request_hash IS DISTINCT FROM OLD.request_hash
 OR NEW.caller IS DISTINCT FROM OLD.caller OR NEW.actor_subject IS DISTINCT FROM OLD.actor_subject
 OR NEW.source_account_id IS DISTINCT FROM OLD.source_account_id OR NEW.destination_account_id IS DISTINCT FROM OLD.destination_account_id
 OR NEW.source_customer_id IS DISTINCT FROM OLD.source_customer_id OR NEW.destination_customer_id IS DISTINCT FROM OLD.destination_customer_id
 OR NEW.amount IS DISTINCT FROM OLD.amount OR NEW.currency IS DISTINCT FROM OLD.currency OR NEW.description IS DISTINCT FROM OLD.description
 OR NEW.authorized_at IS DISTINCT FROM OLD.authorized_at
 OR (OLD.status<>'AUTHORIZED' AND (NEW.status IS DISTINCT FROM OLD.status OR NEW.error_status IS DISTINCT FROM OLD.error_status
    OR NEW.error_code IS DISTINCT FROM OLD.error_code OR NEW.error_message IS DISTINCT FROM OLD.error_message OR NEW.finalized_at IS DISTINCT FROM OLD.finalized_at)) THEN
  RAISE EXCEPTION 'Transfer authorization and final outcome are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER transfer_intent_guard BEFORE UPDATE OR DELETE ON transfer_posting_intents FOR EACH ROW EXECUTE FUNCTION mb_transfer_intent_guard();
CREATE FUNCTION mb_transfer_receipt_reconciles() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF NEW.status='REJECTED' AND EXISTS(SELECT 1 FROM account_operations WHERE id=NEW.operation_id) THEN
  RAISE EXCEPTION 'A posted operation cannot be rejected' USING ERRCODE='23514';
 END IF;
 IF NEW.status='POSTED' AND NOT EXISTS(SELECT 1 FROM account_operations WHERE id=NEW.operation_id AND reference_id=NEW.transfer_id
    AND type='TRANSFER' AND status='POSTED' AND request_hash=NEW.request_hash AND caller=NEW.caller AND actor_subject=NEW.actor_subject) THEN
  RAISE EXCEPTION 'Transfer receipt requires a matching posting' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER transfer_receipt_reconciles AFTER INSERT OR UPDATE ON transfer_posting_intents
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_transfer_receipt_reconciles();

CREATE FUNCTION mb_transfer_rejection_is_final() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF NEW.type='TRANSFER' AND EXISTS(SELECT 1 FROM transfer_posting_intents WHERE operation_id=NEW.id AND status='REJECTED') THEN
  RAISE EXCEPTION 'A rejected transfer cannot be posted' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER transfer_rejection_is_final BEFORE INSERT ON account_operations FOR EACH ROW EXECUTE FUNCTION mb_transfer_rejection_is_final();
