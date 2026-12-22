package com.deliverymandate.order.client;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

public interface ProductClient {

    /** What the order needs to know about one product: its price and the shop that sells it. */
    record ProductInfo(BigDecimal price, UUID shopId, UUID ownerId, boolean shopOpen) {
    }

    /**
     * Current price and shop of the given products. Unknown or inactive products are absent from the result.
     *
     * @throws com.deliverymandate.order.service.ProductServiceUnavailableException if product-service can't answer
     */
    Map<UUID, ProductInfo> lookup(Collection<UUID> productIds);
}
