package com.minibank.card;

import java.util.UUID;
import java.time.Instant;
public record CardResponse(UUID id, UUID customerId, UUID accountId, UUID productId, UUID orderId, String maskedNumber,
        String expiry, CardStatus status, Instant createdAt, Instant updatedAt, Instant activatedAt, long version) {
    static CardResponse from(Card c) { return new CardResponse(c.getId(),c.getCustomerId(),c.getAccountId(),c.getProductId(),c.getOrderId(),c.getMaskedNumber(),c.getExpiry(),c.getStatus(),c.getCreatedAt(),c.getUpdatedAt(),c.getActivatedAt(),c.getVersion()); }
}
