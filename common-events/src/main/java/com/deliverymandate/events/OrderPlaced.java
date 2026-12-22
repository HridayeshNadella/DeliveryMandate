package com.deliverymandate.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by order-service (via the outbox poller) to the {@code order-events} topic
 * whenever a new order is successfully created.
 * <p>
 * {@code eventId} is used by every consumer for idempotency: Kafka gives at-least-once
 * delivery, so the same eventId can arrive more than once. Consumers must check
 * eventId against their own "processed events" record before acting on it.
 */
public record OrderPlaced(
        UUID eventId,
        UUID orderId,
        UUID customerId,
        List<Item> items,
        BigDecimal totalAmount,
        Instant occurredAt
) {
    public record Item(UUID productId, int quantity, BigDecimal unitPrice) {
    }
}
