package com.minibank.transfer;

import java.util.UUID;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonFormat;
public record TransferResponse(UUID id,UUID customerId,UUID sourceAccountId,UUID destinationAccountId,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal amount,String currency,TransferStatus status,String idempotencyKey,
        String reference,UUID operationId,Instant createdAt,Instant completedAt,String failureCode,Integer failureHttpStatus) {
    static TransferResponse from(Transfer t) { return new TransferResponse(t.getId(),t.getCustomerId(),t.getSourceAccountId(),t.getDestinationAccountId(),t.getAmount(),t.getCurrency(),t.getStatus(),
        t.getIdempotencyKey(),t.getReference(),t.getOperationId(),t.getCreatedAt(),t.getCompletedAt(),t.getFailureCode(),t.getFailureHttpStatus()); }
}
