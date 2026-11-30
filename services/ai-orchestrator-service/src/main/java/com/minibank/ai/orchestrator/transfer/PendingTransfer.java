package com.minibank.ai.orchestrator.transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import com.minibank.ai.TransferAction;
import com.minibank.ai.BankingContracts.*;

/** Immutable intent. Only the store may transition its durable lifecycle. */
public record PendingTransfer(UUID id,UUID sessionId,String userId,UUID customerId,UUID sourceAccountId,
        UUID destinationAccountId,BigDecimal amount,String currency,String reference,String idempotencyKey,
        Instant expiry,String status,String sourceMask,String destinationMask,UUID transferId,UUID operationId,
        String receiptReference,String failureCode,UUID leaseId) {
    public TransferInput input(){return new TransferInput(sourceAccountId,destinationAccountId,amount,currency);}
    public boolean terminal(){return java.util.Set.of("COMPLETED","FAILED","CANCELLED","EXPIRED").contains(status);}
    public TransferAction view(){return new TransferAction(id,sourceMask,destinationMask,amount.toPlainString(),currency,
            reference,expiry,status,transferId,operationId,receiptReference,failureCode);}
    public boolean matches(TransferReceipt receipt){
        return receipt!=null && receipt.id()!=null && receipt.operationId()!=null && receipt.reference()!=null
                && customerId.equals(receipt.customerId()) && idempotencyKey.equals(receipt.idempotencyKey())
                && sourceAccountId.equals(receipt.sourceAccountId()) && destinationAccountId.equals(receipt.destinationAccountId())
                && receipt.amount()!=null && amount.compareTo(receipt.amount())==0 && currency.equals(receipt.currency())
                && (transferId==null||transferId.equals(receipt.id())) && (operationId==null||operationId.equals(receipt.operationId()))
                && java.util.Set.of("PENDING","COMPLETED","FAILED").contains(receipt.status())
                && (!"FAILED".equals(receipt.status())||receipt.failureCode()!=null);
    }
}
