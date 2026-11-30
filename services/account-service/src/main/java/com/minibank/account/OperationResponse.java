package com.minibank.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OperationResponse(UUID operationId, UUID referenceId, OperationType type, OperationStatus status,
        @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal sourceBalance, @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal destinationBalance, Instant createdAt, List<LedgerEntryResponse> entries) {
    public OperationResponse { entries = List.copyOf(entries); }
}
