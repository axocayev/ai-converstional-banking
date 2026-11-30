package com.minibank.card;

import java.time.Instant;
import java.util.UUID;
public final class CardEvents {
    public record CardOrdered(UUID eventId, String eventType, int schemaVersion, Instant occurredAt, UUID orderId, UUID customerId, UUID accountId, UUID productId) {}
    public record CardIssued(UUID eventId, String eventType, int schemaVersion, Instant occurredAt, UUID orderId, UUID cardId, UUID customerId, UUID accountId, UUID productId) {}
    private CardEvents() {}
}
