DO $$
BEGIN
 IF EXISTS (
   SELECT 1 FROM account_operations o
   WHERE o.type='DEPOSIT_FUNDING' AND NOT EXISTS (
     SELECT 1 FROM deposit_liabilities l JOIN deposit_liability_entries e ON e.liability_id=l.id
     WHERE l.funding_operation_id=o.id AND e.operation_id=o.id
       AND l.application_id=o.reference_id AND l.principal=o.amount AND e.amount=o.amount
       AND l.currency=o.currency AND e.currency=o.currency
   )
 ) THEN
   RAISE EXCEPTION 'Historical deposit funding lacks a matching liability credit; reconcile before startup' USING ERRCODE='23514';
 END IF;
END $$;
