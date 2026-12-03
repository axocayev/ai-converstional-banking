package com.minibank.transfer;

import java.util.UUID;
import java.math.BigDecimal;
public record TransferWork(UUID id,UUID operationId,String postingKey,UUID sourceAccountId,UUID destinationAccountId,
        BigDecimal amount,String currency,String description,UUID leaseId,java.time.Instant createdAt) {}
