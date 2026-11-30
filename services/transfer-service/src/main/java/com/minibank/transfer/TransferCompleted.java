package com.minibank.transfer;

import java.util.UUID;
import java.math.BigDecimal;
import java.time.Instant;
public record TransferCompleted(UUID eventId,String eventType,int schemaVersion,Instant occurredAt,UUID transferId,UUID operationId,
        UUID customerId,UUID sourceAccountId,UUID destinationAccountId,String amount,String currency,String reference) {}
