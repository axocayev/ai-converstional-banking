package com.minibank.card;

import java.util.UUID;
@FunctionalInterface
public interface CardAccountClient {
    record Eligibility(UUID accountId, UUID customerId, String currency, String status) {}
    Eligibility read(UUID accountId);
}
