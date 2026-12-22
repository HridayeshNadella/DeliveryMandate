package com.deliverymandate.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published by inventory-service to the {@code inventory-events} topic once every
 * line item of an order has had its stock successfully reserved/decremented.
 */
public record InventoryUpdated(
        UUID eventId,
        UUID orderId,
        UUID customerId,
        List<LineResult> results,
        Instant occurredAt
) {
    public record LineResult(UUID productId, int quantityReserved, int remainingStock) {
    }
}
