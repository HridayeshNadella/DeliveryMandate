package com.deliverymandate.product.client;

import java.util.UUID;

/** Stock lives in inventory-service. The product service only sets it, and only after checking who owns the product. */
public interface InventoryClient {

    /** @throws RuntimeException if inventory-service can't be reached or refuses */
    void setStock(UUID productId, int available);
}
