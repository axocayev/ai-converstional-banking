CREATE FUNCTION mb_loan_intent_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Loan authorizations cannot be deleted' USING ERRCODE='23514'; END IF;
 IF NEW.operation_id IS DISTINCT FROM OLD.operation_id OR NEW.application_id IS DISTINCT FROM OLD.application_id
 OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key OR NEW.request_hash IS DISTINCT FROM OLD.request_hash
 OR NEW.caller IS DISTINCT FROM OLD.caller OR NEW.actor_subject IS DISTINCT FROM OLD.actor_subject
 OR NEW.destination_account_id IS DISTINCT FROM OLD.destination_account_id
 OR NEW.destination_customer_id IS DISTINCT FROM OLD.destination_customer_id
 OR NEW.amount IS DISTINCT FROM OLD.amount OR NEW.currency IS DISTINCT FROM OLD.currency OR NEW.description IS DISTINCT FROM OLD.description
 OR NEW.authorized_at IS DISTINCT FROM OLD.authorized_at
 OR (OLD.status<>'AUTHORIZED' AND (NEW.status IS DISTINCT FROM OLD.status OR NEW.error_status IS DISTINCT FROM OLD.error_status
    OR NEW.error_code IS DISTINCT FROM OLD.error_code OR NEW.error_message IS DISTINCT FROM OLD.error_message OR NEW.finalized_at IS DISTINCT FROM OLD.finalized_at)) THEN
  RAISE EXCEPTION 'Loan authorization and final outcome are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER loan_intent_guard BEFORE UPDATE OR DELETE ON loan_disbursement_intents FOR EACH ROW EXECUTE FUNCTION mb_loan_intent_guard();
CREATE FUNCTION mb_loan_receipt_reconciles() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF NEW.status='REJECTED' AND EXISTS(SELECT 1 FROM account_operations WHERE id=NEW.operation_id) THEN
  RAISE EXCEPTION 'A posted operation cannot be rejected' USING ERRCODE='23514';
 END IF;
 IF NEW.status='POSTED' AND NOT EXISTS(SELECT 1 FROM account_operations WHERE id=NEW.operation_id AND reference_id=NEW.application_id
    AND type='LOAN_DISBURSEMENT' AND status='POSTED' AND request_hash=NEW.request_hash AND caller=NEW.caller AND actor_subject=NEW.actor_subject) THEN
  RAISE EXCEPTION 'Loan receipt requires a matching posting' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER loan_receipt_reconciles AFTER INSERT OR UPDATE ON loan_disbursement_intents
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_loan_receipt_reconciles();

CREATE FUNCTION mb_loan_rejection_is_final() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
 IF NEW.type='LOAN_DISBURSEMENT' AND EXISTS(SELECT 1 FROM loan_disbursement_intents WHERE operation_id=NEW.id AND status='REJECTED') THEN
  RAISE EXCEPTION 'A rejected loan cannot be posted' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER loan_rejection_is_final BEFORE INSERT ON account_operations FOR EACH ROW EXECUTE FUNCTION mb_loan_rejection_is_final();
