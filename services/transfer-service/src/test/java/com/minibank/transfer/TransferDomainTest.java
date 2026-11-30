package com.minibank.transfer;

import java.math.BigDecimal;
import java.util.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TransferDomainTest {
    CreateTransferRequest request(String amount) { return new CreateTransferRequest(UUID.randomUUID(),UUID.randomUUID(),new BigDecimal(amount),"AZN"); }
    @Test void normalizesAmountsAndBindsStableRequestIdentity() {
        var request=request("1.2");var customer=UUID.randomUUID();var t=new Transfer(request,"alice",customer,"key");
        assertEquals(new BigDecimal("1.20"),t.getAmount());assertTrue(t.matches(request,customer));
        assertFalse(t.matches(request,UUID.randomUUID()));assertNotEquals(t.getId(),t.getOperationId());
        var work=t.claim();assertEquals(t.getOperationId(),work.operationId());assertFalse(t.available());assertTrue(t.holds(work.leaseId()));
        t.pending("POSTING_OUTCOME_UNKNOWN");assertEquals(TransferStatus.PENDING,t.getStatus());assertNull(t.getCompletedAt());assertTrue(t.available());
    }
    @Test void completedAndRejectedTransfersCannotBeClaimedAgain() {
        var completed=new Transfer(request("1.00"),"alice",UUID.randomUUID(),"done");completed.claim();completed.complete(Instant.now());
        assertFalse(completed.available());assertEquals(TransferStatus.COMPLETED,completed.getStatus());assertNotNull(completed.getCompletedAt());
        var failed=new Transfer(request("1.00"),"alice",UUID.randomUUID(),"failed");failed.claim();failed.fail("INSUFFICIENT_FUNDS",409);
        assertFalse(failed.available());assertEquals(TransferStatus.FAILED,failed.getStatus());assertNull(failed.getCompletedAt());assertNotNull(failed.getFailedAt());
    }
    @Test void rejectsNonpositiveExcessPrecisionUnsupportedAndSameAccounts() {
        for(String amount:List.of("0","-1","0.001","1.230","100000000000000000.00")) assertThrows(TransferProblem.class,() -> TransferService.validate(request(amount)));
        var r=request("1.00");
        assertThrows(TransferProblem.class,() -> TransferService.validate(new CreateTransferRequest(r.sourceAccountId(),r.sourceAccountId(),r.amount(),"AZN")));
        assertThrows(TransferProblem.class,() -> TransferService.validate(new CreateTransferRequest(r.sourceAccountId(),r.destinationAccountId(),r.amount(),"USD")));
    }
    @Test void requiresMatchingOperationReferenceAndBothLedgerLegsForCompletion() {
        var t=new Transfer(request("1.00"),"alice",UUID.randomUUID(),"key");var w=t.claim();
        var entries=List.of(new AccountPostingClient.Entry(w.sourceAccountId(),"DEBIT",w.amount(),"AZN"),new AccountPostingClient.Entry(w.destinationAccountId(),"CREDIT",w.amount(),"AZN"));
        var op=new AccountPostingClient.Operation(w.operationId(),w.id(),"TRANSFER","POSTED",Instant.now(),entries);
        assertTrue(TransferProcessor.terminal(w,new AccountPostingClient.Outcome(w.operationId(),w.id(),"POSTED",null,null,null,op)));
        assertFalse(TransferProcessor.terminal(w,new AccountPostingClient.Outcome(UUID.randomUUID(),w.id(),"POSTED",null,null,null,op)));
        assertFalse(TransferProcessor.terminal(w,new AccountPostingClient.Outcome(w.operationId(),w.id(),"POSTED",null,null,null,new AccountPostingClient.Operation(w.operationId(),w.id(),"TRANSFER","POSTED",Instant.now(),entries.subList(0,1)))));
        assertFalse(TransferProcessor.terminal(w,new AccountPostingClient.Outcome(w.operationId(),w.id(),"AUTHORIZED",null,null,null,null)));
    }
}
