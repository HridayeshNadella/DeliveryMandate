package com.deliverymandate.order.config;

import com.deliverymandate.order.client.ProductClient;
import com.deliverymandate.order.client.RestProductClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class ProductClientConfig {

    @Bean
    ProductClient productClient(@Value("${app.product-service.url}") String url,
                                @Value("${app.product-service.connect-timeout-ms:1000}") long connectMs,
                                @Value("${app.product-service.read-timeout-ms:2000}") long readMs) {
        return new RestProductClient(url, Duration.ofMillis(connectMs), Duration.ofMillis(readMs),
                RestProductClient.defaultBreaker());
    }
}
