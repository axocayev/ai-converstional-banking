package com.minibank.transfer;

import java.util.*;
import org.springframework.stereotype.Service;
@Service
public class TransferProcessor {
    private final TransferTransactions transactions;private final AccountPostingClient account;
    public TransferProcessor(TransferTransactions transactions,AccountPostingClient account) { this.transactions=transactions;this.account=account; }
    public void advance(UUID id,String customerAccessToken) {
        var claimed=transactions.claim(id);if(claimed.isEmpty()) return;var work=claimed.get();
        try {
            var known=account.outcome(work.operationId());
            if(known.isPresent() && terminal(work,known.get())) { transactions.finish(work,known.get());return; }
            if(known.isEmpty() && customerAccessToken==null) { transactions.pending(work,"AUTHORIZATION_REQUIRED");return; }
            if(known.isPresent() && (!validIdentity(work,known.get()) || !"AUTHORIZED".equals(known.get().status()))) { transactions.pending(work,"POSTING_RESPONSE_INVALID");return; }
            try { account.post(work,customerAccessToken); }
            catch(RuntimeException uncertain) {
                // A 4xx/5xx, disconnect or timeout is not a durable negative receipt.
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Transfer posting response unavailable transferId={} failureType={}",id,uncertain.getClass().getSimpleName());
            }
            var result=account.outcome(work.operationId());
            if(result.isPresent() && terminal(work,result.get())) transactions.finish(work,result.get());
            else transactions.pending(work,result.isEmpty()?"AUTHORIZATION_REQUIRED":"POSTING_OUTCOME_UNKNOWN");
        } catch(RuntimeException uncertain) {
            transactions.pending(work,"POSTING_OUTCOME_UNKNOWN");
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Transfer reconciliation deferred transferId={} failureType={}",id,uncertain.getClass().getSimpleName());
        }
    }
    static boolean validIdentity(TransferWork work,AccountPostingClient.Outcome result) {
        return work.operationId().equals(result.operationId()) && work.id().equals(result.transferId());
    }
    static boolean terminal(TransferWork work,AccountPostingClient.Outcome result) {
        if(!validIdentity(work,result)) return false;
        if("REJECTED".equals(result.status())) return result.errorStatus()!=null && result.errorStatus()>=400 && result.errorStatus()<500 && result.errorCode()!=null;
        if(!"POSTED".equals(result.status()) || result.operation()==null) return false;
        var op=result.operation();
        if(!work.operationId().equals(op.operationId()) || !work.id().equals(op.referenceId()) || !"TRANSFER".equals(op.type()) || !"POSTED".equals(op.status()) || op.createdAt()==null || op.entries()==null || op.entries().size()!=2) return false;
        return op.entries().stream().filter(e -> leg(work,e,"DEBIT",work.sourceAccountId())).count()==1 &&
                op.entries().stream().filter(e -> leg(work,e,"CREDIT",work.destinationAccountId())).count()==1;
    }
    private static boolean leg(TransferWork work,AccountPostingClient.Entry entry,String direction,UUID account) {
        return account.equals(entry.accountId()) && direction.equals(entry.direction()) && entry.amount()!=null && work.amount().compareTo(entry.amount())==0 && work.currency().equals(entry.currency());
    }
}
