CREATE FUNCTION mb_deposit_liability_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 RAISE EXCEPTION 'Deposit liability records are immutable' USING ERRCODE='23514';
END $$;
CREATE TRIGGER deposit_liabilities_immutable BEFORE UPDATE OR DELETE ON deposit_liabilities FOR EACH ROW EXECUTE FUNCTION mb_deposit_liability_immutable();
CREATE TRIGGER deposit_liability_entries_immutable BEFORE UPDATE OR DELETE ON deposit_liability_entries FOR EACH ROW EXECUTE FUNCTION mb_deposit_liability_immutable();
CREATE FUNCTION mb_deposit_liability_reconciles() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE o account_operations%ROWTYPE;
DECLARE n INTEGER;
BEGIN
 SELECT * INTO o FROM account_operations WHERE id=NEW.funding_operation_id;
 IF o.type<>'DEPOSIT_FUNDING' OR o.status<>'POSTED' OR o.reference_id<>NEW.application_id OR o.source_account_id<>NEW.source_account_id
    OR o.actor_subject<>NEW.owner_subject OR o.amount<>NEW.principal OR o.currency<>NEW.currency OR o.created_at<>NEW.opened_at THEN
   RAISE EXCEPTION 'Deposit liability does not match source posting' USING ERRCODE='23514';
 END IF;
 SELECT count(*) INTO n FROM deposit_liability_entries e WHERE e.liability_id=NEW.id AND e.operation_id=o.id AND e.direction='CREDIT'
    AND e.amount=o.amount AND e.currency=o.currency AND e.booking_time=o.created_at;
 IF n<>1 THEN RAISE EXCEPTION 'Deposit liability requires exactly one matching credit' USING ERRCODE='23514'; END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER deposit_liability_reconciles AFTER INSERT ON deposit_liabilities DEFERRABLE INITIALLY DEFERRED
 FOR EACH ROW EXECUTE FUNCTION mb_deposit_liability_reconciles();
CREATE FUNCTION mb_deposit_posting_reconciles() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE n INTEGER;
BEGIN
 IF NEW.type='DEPOSIT_FUNDING' THEN
   SELECT count(*) INTO n FROM deposit_liabilities l JOIN deposit_liability_entries e ON e.liability_id=l.id
     WHERE l.funding_operation_id=NEW.id AND e.operation_id=NEW.id AND l.application_id=NEW.reference_id AND l.principal=NEW.amount
       AND e.amount=NEW.amount AND l.currency=NEW.currency AND e.currency=NEW.currency AND l.owner_subject=NEW.actor_subject;
   IF n<>1 THEN RAISE EXCEPTION 'Deposit posting requires matching liability credit' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER deposit_posting_reconciles AFTER INSERT ON account_operations DEFERRABLE INITIALLY DEFERRED
 FOR EACH ROW EXECUTE FUNCTION mb_deposit_posting_reconciles();
