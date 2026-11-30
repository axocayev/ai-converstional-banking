package com.minibank.card;

import java.util.UUID;
import java.time.Instant;
public record CardOrderResponse(UUID id, UUID customerId, UUID accountId, UUID productId, CardOrderStatus status,
        Instant createdAt, Instant updatedAt, String createdBy, Instant reviewedAt, String reviewedBy, String rejectionReason, long version) {
    static CardOrderResponse from(CardOrder o) { return new CardOrderResponse(o.getId(),o.getCustomerId(),o.getAccountId(),o.getProductId(),o.getStatus(),o.getCreatedAt(),o.getUpdatedAt(),o.getCreatedBy(),o.getReviewedAt(),o.getReviewedBy(),o.getRejectionReason(),o.getVersion()); }
}
