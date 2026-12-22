package com.deliverymandate.product.client;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

public class RestInventoryClient implements InventoryClient {

    private final RestClient client;

    public RestInventoryClient(String baseUrl) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    @Override
    public void setStock(UUID productId, int available) {
        client.put().uri("/stock/{id}", productId).body(Map.of("available", available)).retrieve().toBodilessEntity();
    }
}
