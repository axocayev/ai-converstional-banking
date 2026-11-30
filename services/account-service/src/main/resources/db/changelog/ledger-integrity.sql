-- PostgreSQL owns the final, deferred financial consistency checks.
CREATE FUNCTION mb_immutable_posting() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Posted financial records are immutable' USING ERRCODE = '23514';
END $$;
CREATE TRIGGER ledger_immutable BEFORE UPDATE OR DELETE ON ledger_entries FOR EACH ROW EXECUTE FUNCTION mb_immutable_posting();
CREATE TRIGGER operation_immutable BEFORE UPDATE OR DELETE ON account_operations FOR EACH ROW EXECUTE FUNCTION mb_immutable_posting();

CREATE FUNCTION mb_account_identity_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.id IS DISTINCT FROM OLD.id OR NEW.owner_subject IS DISTINCT FROM OLD.owner_subject
     OR NEW.account_number IS DISTINCT FROM OLD.account_number OR NEW.currency IS DISTINCT FROM OLD.currency
     OR NEW.created_at IS DISTINCT FROM OLD.created_at
     OR (OLD.customer_id IS NOT NULL AND NEW.customer_id IS DISTINCT FROM OLD.customer_id) THEN
    RAISE EXCEPTION 'Account identity is immutable' USING ERRCODE = '23514';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER account_identity_immutable BEFORE UPDATE ON accounts FOR EACH ROW EXECUTE FUNCTION mb_account_identity_guard();

CREATE FUNCTION mb_account_reconciles() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE account_uuid uuid; stored numeric; booked numeric;
BEGIN
  IF TG_TABLE_NAME = 'accounts' THEN account_uuid := NEW.id; ELSE account_uuid := NEW.account_id; END IF;
  SELECT balance INTO stored FROM accounts WHERE id = account_uuid;
  SELECT COALESCE(SUM(CASE direction WHEN 'CREDIT' THEN amount ELSE -amount END),0)
    INTO booked FROM ledger_entries WHERE account_id = account_uuid;
  IF stored IS DISTINCT FROM booked THEN
    RAISE EXCEPTION 'Account balance does not reconcile with ledger' USING ERRCODE = '23514';
  END IF;
  RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER account_balance_reconciles AFTER INSERT OR UPDATE ON accounts
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_account_reconciles();
CREATE CONSTRAINT TRIGGER ledger_balance_reconciles AFTER INSERT ON ledger_entries
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_account_reconciles();

CREATE FUNCTION mb_operation_reconciles() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE operation_uuid uuid; op account_operations%ROWTYPE; legs integer; debits integer; credits integer;
BEGIN
  IF TG_TABLE_NAME = 'account_operations' THEN operation_uuid := NEW.id; ELSE operation_uuid := NEW.operation_id; END IF;
  SELECT * INTO op FROM account_operations WHERE id = operation_uuid;
  SELECT COUNT(*),
    COUNT(*) FILTER (WHERE direction='DEBIT' AND account_id=op.source_account_id AND amount=op.amount AND currency=op.currency AND description=op.description AND booking_time=op.created_at),
    COUNT(*) FILTER (WHERE direction='CREDIT' AND account_id=op.destination_account_id AND amount=op.amount AND currency=op.currency AND description=op.description AND booking_time=op.created_at)
    INTO legs,debits,credits FROM ledger_entries WHERE operation_id=operation_uuid;
  IF (op.type='TRANSFER' AND (legs<>2 OR debits<>1 OR credits<>1))
     OR (op.type='DEPOSIT_FUNDING' AND (legs<>1 OR debits<>1 OR credits<>0))
     OR (op.type IN ('LOAN_DISBURSEMENT','DEV_INITIALIZATION','MIGRATION_OPENING') AND (legs<>1 OR debits<>0 OR credits<>1)) THEN
    RAISE EXCEPTION 'Operation ledger legs are inconsistent' USING ERRCODE = '23514';
  END IF;
  RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER operation_legs_reconcile AFTER INSERT ON account_operations
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_operation_reconciles();
CREATE CONSTRAINT TRIGGER ledger_legs_reconcile AFTER INSERT ON ledger_entries
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_operation_reconciles();
