package com.deliverymandate.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by inventory-service to the {@code inventory-events} topic when one or
 * more line items of an order could not be fully reserved. notification-service
 * consumes this to alert the customer; order-service may consume it to mark the
 * order as failed/cancelled (left as a future extension).
 */
public record OutOfStock(
        UUID eventId,
        UUID orderId,
        UUID customerId,
        List<UUID> unavailableProductIds,
        Instant occurredAt
) {
}
