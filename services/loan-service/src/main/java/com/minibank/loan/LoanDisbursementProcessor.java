package com.minibank.loan;

import java.util.*;
import org.springframework.stereotype.Service;
@Service
public class LoanDisbursementProcessor {
 private final LoanTransactions transactions;private final LoanAccountClient account;
 public LoanDisbursementProcessor(LoanTransactions transactions,LoanAccountClient account) { this.transactions=transactions;this.account=account; }
 public void advance(UUID id) {
    var claimed=transactions.claim(id);if(claimed.isEmpty()) return;var work=claimed.get();
    try {
        var known=account.outcome(work.operationId());
        if(known.isPresent() && terminal(work,known.get())) { transactions.finish(work,known.get());return; }
        if(known.isPresent() && (!identity(work,known.get()) || !"AUTHORIZED".equals(known.get().status()))) { transactions.pending(work,"DISBURSEMENT_RESPONSE_INVALID");return; }
        try { account.post(work); }
        catch(RuntimeException uncertain) { org.slf4j.LoggerFactory.getLogger(getClass()).warn("Loan posting response unavailable applicationId={} failureType={}",id,uncertain.getClass().getSimpleName()); }
        var result=account.outcome(work.operationId());
        if(result.isPresent() && terminal(work,result.get())) transactions.finish(work,result.get());else transactions.pending(work,"DISBURSEMENT_OUTCOME_UNKNOWN");
    } catch(RuntimeException uncertain) {
        transactions.pending(work,"DISBURSEMENT_OUTCOME_UNKNOWN");org.slf4j.LoggerFactory.getLogger(getClass()).warn("Loan reconciliation deferred applicationId={} failureType={}",id,uncertain.getClass().getSimpleName());
    }
 }
 static boolean identity(DisbursementWork work,LoanAccountClient.Outcome result) { return work.operationId().equals(result.operationId()) && work.applicationId().equals(result.applicationId()); }
 static boolean terminal(DisbursementWork work,LoanAccountClient.Outcome result) {
    if(!identity(work,result)) return false;
    if("REJECTED".equals(result.status())) return result.errorStatus()!=null && result.errorStatus()>=400 && result.errorStatus()<500 && result.errorCode()!=null;
    if(!"POSTED".equals(result.status()) || result.operation()==null) return false;
    var op=result.operation();
    if(!work.operationId().equals(op.operationId()) || !work.applicationId().equals(op.referenceId()) || !"LOAN_DISBURSEMENT".equals(op.type()) || !"POSTED".equals(op.status()) || op.createdAt()==null || op.entries()==null || op.entries().size()!=1) return false;
    var entry=op.entries().getFirst();return work.accountId().equals(entry.accountId()) && "CREDIT".equals(entry.direction()) && entry.amount()!=null && work.amount().compareTo(entry.amount())==0 && work.currency().equals(entry.currency());
 }
}
