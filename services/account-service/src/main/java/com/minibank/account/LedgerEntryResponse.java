package com.minibank.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(UUID id, UUID operationId, UUID accountId, Direction direction,
        @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal amount, String currency, Instant bookingTime, String description) {
    static LedgerEntryResponse from(LedgerEntry e) { return new LedgerEntryResponse(e.getId(), e.getOperationId(), e.getAccountId(),
            e.getDirection(), e.getAmount(), e.getCurrency(), e.getBookingTime(), e.getDescription()); }
}
