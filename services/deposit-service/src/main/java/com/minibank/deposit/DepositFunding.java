package com.minibank.deposit;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;
@Service
public class DepositFunding {
 private final DepositStore store;private final DepositAccountClient accounts;
 public DepositFunding(DepositStore store,DepositAccountClient accounts){this.store=store;this.accounts=accounts;}
 public Application advance(UUID id,String customerBearer){
  var a=store.work(id);if("FUNDED".equals(a.status())){store.activate(id);return store.work(id);}if(!"REQUESTED".equals(a.status()))return a;
  try {
   var receipt=accounts.outcome(a.operationId());
   if(receipt.isEmpty() || "AUTHORIZED".equals(receipt.get().status())) {
    // New authorization needs a validated delegated customer token. A stored authorization can be resumed with the same operation ID.
    if(receipt.isPresent() || customerBearer!=null) {try{accounts.post(a,customerBearer);}catch(RestClientResponseException ignored){/* Query the durable receipt. */}}
    receipt=accounts.outcome(a.operationId());
   }
   if(receipt.isEmpty()) {store.defer(id);return store.work(id);}
   var outcome=receipt.get();
   if("REJECTED".equals(outcome.status())){store.failed(id,outcome.errorCode());return store.work(id);}
   if("POSTED".equals(outcome.status())){verify(a,outcome);store.fundedAndActivate(id,outcome);return store.work(id);}
  } catch(DepositProblem e){if(e.status()!=503)throw e;}
    catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("Deposit funding outcome uncertain applicationId={} failureType={}",id,e.getClass().getSimpleName());}
  store.defer(id);return store.work(id);
 }
 static void verify(Application a,Outcome o){
  if(!a.operationId().equals(o.operationId())||!a.id().equals(o.applicationId())||o.operation()==null||o.liabilityCredit()==null)throw new IllegalStateException("Invalid funding receipt");
  var op=o.operation();var credit=o.liabilityCredit();
  if(!a.operationId().equals(op.operationId())||!a.id().equals(op.referenceId())||!"DEPOSIT_FUNDING".equals(op.type())||!"POSTED".equals(op.status())||op.createdAt()==null||op.entries()==null||op.entries().size()!=1)throw new IllegalStateException("Invalid current-account debit");
  var debit=op.entries().getFirst();if(!a.sourceAccountId().equals(debit.accountId())||!"DEBIT".equals(debit.direction())||a.amount().compareTo(debit.amount())!=0||!"AZN".equals(debit.currency()))throw new IllegalStateException("Mismatched current-account debit");
  if(credit.liabilityId()==null||!a.id().equals(credit.applicationId())||!a.customerId().equals(credit.customerId())||!a.sourceAccountId().equals(credit.sourceAccountId())||!a.operationId().equals(credit.operationId())||!"CREDIT".equals(credit.direction())||a.amount().compareTo(credit.amount())!=0||!"AZN".equals(credit.currency())||credit.bookingTime()==null||!op.createdAt().equals(credit.bookingTime()))throw new IllegalStateException("Mismatched liability credit");
 }
}
