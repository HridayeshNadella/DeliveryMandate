package com.deliverymandate.order.client;

import com.deliverymandate.order.service.ProductServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Calls product-service with a short connect/read timeout inside a circuit breaker: when product-service is down or
 * slow, order placement fails fast with 503 instead of tying up request threads.
 */
public class RestProductClient implements ProductClient {

    record LookupView(UUID id, BigDecimal price, UUID shopId, UUID ownerId, boolean shopOpen) {
    }

    private final RestClient client;
    private final CircuitBreaker breaker;

    public RestProductClient(String baseUrl, Duration connectTimeout, Duration readTimeout, CircuitBreaker breaker) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(readTimeout);
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.breaker = breaker;
    }

    public static CircuitBreaker defaultBreaker() {
        return CircuitBreaker.of("product-service", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .build());
    }

    @Override
    public Map<UUID, ProductInfo> lookup(Collection<UUID> productIds) {
        try {
            List<LookupView> views = breaker.executeSupplier(() -> client.post().uri("/products/lookup")
                    .body(Map.of("ids", productIds))
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<LookupView>>() { }));
            return views.stream().collect(Collectors.toMap(LookupView::id, v -> new ProductInfo(v.price(), v.shopId(), v.ownerId(), v.shopOpen()), (a, b) -> a, java.util.HashMap::new));
        } catch (CallNotPermittedException e) {
            throw new ProductServiceUnavailableException("product-service circuit is open", e);
        } catch (RuntimeException e) {
            throw new ProductServiceUnavailableException("product-service call failed: " + e.getMessage(), e);
        }
    }
}
