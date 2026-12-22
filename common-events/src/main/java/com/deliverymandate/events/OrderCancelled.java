package com.deliverymandate.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Published by order-service to {@code order-events} when an order is cancelled (by the customer or by the
 * stuck-order sweeper). inventory-service releases any stock it reserved for the order. Keyed by orderId like
 * OrderPlaced, so it is always processed after the OrderPlaced for the same order (same partition).
 */
public record OrderCancelled(
        UUID eventId,
        UUID orderId,
        UUID customerId,
        String reason,
        Instant occurredAt
) {
}
