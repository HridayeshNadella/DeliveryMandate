package com.deliverymandate.product.config;

import com.deliverymandate.product.client.InventoryClient;
import com.deliverymandate.product.client.RestInventoryClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class InventoryClientConfig {

    @Bean
    InventoryClient inventoryClient(@Value("${app.inventory.url:http://localhost:8084}") String url) {
        return new RestInventoryClient(url);
    }
}
