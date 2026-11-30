CREATE FUNCTION mb_transfer_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Transfers cannot be deleted' USING ERRCODE='23514'; END IF;
 IF NEW.id IS DISTINCT FROM OLD.id OR NEW.owner_subject IS DISTINCT FROM OLD.owner_subject
 OR (OLD.customer_id IS NOT NULL AND NEW.customer_id IS DISTINCT FROM OLD.customer_id)
 OR NEW.source_account_id IS DISTINCT FROM OLD.source_account_id OR NEW.destination_account_id IS DISTINCT FROM OLD.destination_account_id
 OR NEW.amount IS DISTINCT FROM OLD.amount OR NEW.currency IS DISTINCT FROM OLD.currency
 OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key OR NEW.operation_id IS DISTINCT FROM OLD.operation_id
 OR NEW.reference IS DISTINCT FROM OLD.reference OR NEW.created_at IS DISTINCT FROM OLD.created_at
 OR (OLD.status<>'PENDING' AND (NEW.status IS DISTINCT FROM OLD.status OR NEW.completed_at IS DISTINCT FROM OLD.completed_at
    OR NEW.failed_at IS DISTINCT FROM OLD.failed_at OR NEW.failure_code IS DISTINCT FROM OLD.failure_code OR NEW.failure_http_status IS DISTINCT FROM OLD.failure_http_status)) THEN
  RAISE EXCEPTION 'Transfer identity and final outcome are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER transfer_guard BEFORE UPDATE OR DELETE ON transfers FOR EACH ROW EXECUTE FUNCTION mb_transfer_guard();
