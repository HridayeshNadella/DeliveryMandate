package com.deliverymandate.order;

import com.deliverymandate.order.client.ProductClient.ProductInfo;

import java.math.BigDecimal;
import java.util.UUID;

/** One fixed open shop that the mocked product service says sells everything in the tests. */
public final class TestShop {
    public static final UUID SHOP = UUID.randomUUID();
    public static final UUID OWNER = UUID.randomUUID();

    private TestShop() {
    }

    public static ProductInfo info(String price) {
        return new ProductInfo(new BigDecimal(price), SHOP, OWNER, true);
    }

    public static ProductInfo info(String price, UUID shop, UUID owner, boolean open) {
        return new ProductInfo(new BigDecimal(price), shop, owner, open);
    }
}
