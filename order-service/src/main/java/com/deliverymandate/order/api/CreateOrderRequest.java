package com.deliverymandate.order.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** The customer comes from the authenticated identity and prices from product-service: neither is client-supplied. */
public record CreateOrderRequest(
        @NotEmpty @Size(max = 100) @Valid List<Item> items,
        com.deliverymandate.order.domain.OrderType orderType,
        @Size(max = 20) String seat
) {
    public CreateOrderRequest(List<Item> items) {
        this(items, null, null);
    }

    public record Item(
            @NotNull UUID productId,
            @Min(1) @Max(1000) int quantity
    ) {
    }
}
