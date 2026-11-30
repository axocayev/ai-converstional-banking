CREATE FUNCTION mb_loan_history_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 RAISE EXCEPTION 'Loan balances and decision audit are immutable in this MVP' USING ERRCODE='23514';
END $$;
CREATE TRIGGER loan_audit_immutable BEFORE UPDATE OR DELETE ON loan_decision_audit FOR EACH ROW EXECUTE FUNCTION mb_loan_history_immutable();
CREATE TRIGGER loan_immutable BEFORE UPDATE OR DELETE ON loans FOR EACH ROW EXECUTE FUNCTION mb_loan_history_immutable();
CREATE FUNCTION mb_loan_application_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Loan applications cannot be deleted' USING ERRCODE='23514'; END IF;
 IF NEW.id IS DISTINCT FROM OLD.id OR NEW.owner_subject IS DISTINCT FROM OLD.owner_subject OR NEW.customer_id IS DISTINCT FROM OLD.customer_id
 OR NEW.product_id IS DISTINCT FROM OLD.product_id OR NEW.disbursement_account_id IS DISTINCT FROM OLD.disbursement_account_id
 OR NEW.amount IS DISTINCT FROM OLD.amount OR NEW.term_months IS DISTINCT FROM OLD.term_months
 OR NEW.annual_interest_rate IS DISTINCT FROM OLD.annual_interest_rate OR NEW.monthly_payment IS DISTINCT FROM OLD.monthly_payment
 OR NEW.idempotency_key IS DISTINCT FROM OLD.idempotency_key OR NEW.operation_id IS DISTINCT FROM OLD.operation_id OR NEW.created_at IS DISTINCT FROM OLD.created_at
 OR (OLD.status<>'SUBMITTED' AND (NEW.decided_at IS DISTINCT FROM OLD.decided_at OR NEW.decided_by IS DISTINCT FROM OLD.decided_by OR NEW.rejection_reason IS DISTINCT FROM OLD.rejection_reason))
 OR (OLD.status='REJECTED' AND NEW.status<>'REJECTED') OR (OLD.status='DISBURSED' AND NEW.status<>'DISBURSED')
 OR (OLD.status='APPROVED' AND NEW.status NOT IN ('APPROVED','DISBURSED'))
 OR (OLD.disbursement_status IN ('FAILED','COMPLETED') AND (NEW.disbursement_status IS DISTINCT FROM OLD.disbursement_status OR NEW.failure_code IS DISTINCT FROM OLD.failure_code OR NEW.failure_http_status IS DISTINCT FROM OLD.failure_http_status)) THEN
  RAISE EXCEPTION 'Application quote, identity and decision are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER loan_application_guard BEFORE UPDATE OR DELETE ON loan_applications FOR EACH ROW EXECUTE FUNCTION mb_loan_application_guard();
CREATE FUNCTION mb_loan_disbursement_consistent() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
DECLARE application_uuid uuid; app loan_applications%ROWTYPE; matches integer;
BEGIN
 IF TG_TABLE_NAME='loans' THEN application_uuid:=NEW.application_id; ELSE application_uuid:=NEW.id; END IF;
 SELECT * INTO app FROM loan_applications WHERE id=application_uuid;
 SELECT count(*) INTO matches FROM loans WHERE application_id=application_uuid AND customer_id=app.customer_id AND owner_subject=app.owner_subject
   AND principal=app.amount AND annual_interest_rate=app.annual_interest_rate;
 IF (app.status='DISBURSED' AND matches<>1) OR (app.status<>'DISBURSED' AND matches<>0) THEN
  RAISE EXCEPTION 'Loan and disbursed application must commit together' USING ERRCODE='23514';
 END IF;
 RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER loan_disbursement_consistent AFTER INSERT OR UPDATE ON loan_applications DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_loan_disbursement_consistent();
CREATE CONSTRAINT TRIGGER loan_application_consistent AFTER INSERT ON loans DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION mb_loan_disbursement_consistent();
