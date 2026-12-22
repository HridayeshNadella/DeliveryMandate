package com.deliverymandate.order.api;

import com.deliverymandate.order.domain.Order;
import com.deliverymandate.order.domain.OrderStatus;
import com.deliverymandate.order.domain.OrderType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        UUID customerId,
        UUID shopId,
        OrderStatus status,
        OrderType orderType,
        String seat,
        BigDecimal totalAmount,
        BigDecimal platformFee,
        Instant createdAt,
        long cancelSecondsLeft,
        String pickupCode,
        List<Item> items
) {
    public record Item(UUID productId, int quantity, BigDecimal unitPrice) {
    }

    /** @param showCode true only when the reader is the customer who placed the order: the OTP is theirs alone */
    public static OrderResponse from(Order o, long windowSeconds, boolean showCode) {
        boolean cancellable = o.getStatus() == OrderStatus.AWAITING_INVENTORY || o.getStatus() == OrderStatus.CONFIRMED;
        long left = cancellable
                ? Math.max(0, Duration.between(Instant.now(), o.getCreatedAt().plusSeconds(windowSeconds)).toSeconds()) : 0;
        return new OrderResponse(o.getId(), o.getCustomerId(), o.getShopId(), o.getStatus(), o.getOrderType(), o.getSeat(),
                o.getTotalAmount(), o.getPlatformFee(), o.getCreatedAt(), left,
                showCode && (o.getStatus() == OrderStatus.ACCEPTED || o.getStatus() == OrderStatus.READY) ? o.getPickupCode() : null,
                o.getItems().stream().map(i -> new Item(i.getProductId(), i.getQuantity(), i.getUnitPrice())).toList());
    }
}
