package com.minibank.account;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(UUID id, UUID customerId, String accountNumber, String currency,
        @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal balance, AccountStatus status, long version, Instant createdAt) {
    static AccountResponse from(Account a) { return new AccountResponse(a.getId(), a.getCustomerId(), a.getAccountNumber(),
            a.getCurrency(), a.getBalance(), a.getStatus(), a.getVersion(), a.getCreatedAt()); }
}
