package com.deliverymandate.order.client;

import com.deliverymandate.order.service.ProductServiceUnavailableException;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RestProductClientTest {

    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int status = 200;
    private volatile long delayMs = 0;
    private volatile String body = "[]";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/products/lookup", ex -> {
            calls.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
            }
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private RestProductClient client(Duration read) {
        return new RestProductClient("http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofMillis(500), read, RestProductClient.defaultBreaker());
    }

    @Test
    void returnsPricesAndOmitsUnknownProducts() {
        UUID known = UUID.randomUUID(), unknown = UUID.randomUUID();
        UUID shop = UUID.randomUUID(), owner = UUID.randomUUID();
        body = "[{\"id\":\"" + known + "\",\"price\":9.5,\"shopId\":\"" + shop + "\",\"ownerId\":\"" + owner + "\",\"shopOpen\":true}]";

        var prices = client(Duration.ofSeconds(2)).lookup(List.of(known, unknown));

        assertThat(prices).containsOnlyKeys(known);
        assertThat(prices.get(known).price()).isEqualByComparingTo("9.5");
        assertThat(prices.get(known).shopId()).isEqualTo(shop);
        assertThat(prices.get(known).ownerId()).isEqualTo(owner);
        assertThat(prices.get(known).shopOpen()).isTrue();
    }

    @Test
    void slowResponseTimesOutAsUnavailable() {
        delayMs = 1500;
        assertThatThrownBy(() -> client(Duration.ofMillis(300)).lookup(List.of(UUID.randomUUID())))
                .isInstanceOf(ProductServiceUnavailableException.class);
    }

    @Test
    void serverErrorsAreUnavailableAndCircuitOpensThenFailsFastWithoutCalling() {
        status = 500;
        RestProductClient c = client(Duration.ofSeconds(1));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> c.lookup(List.of(UUID.randomUUID()))).isInstanceOf(ProductServiceUnavailableException.class);
        }
        int callsWhenOpened = calls.get();

        assertThatThrownBy(() -> c.lookup(List.of(UUID.randomUUID())))
                .isInstanceOf(ProductServiceUnavailableException.class).hasMessageContaining("circuit is open");
        assertThat(calls.get()).as("no request is made while the circuit is open").isEqualTo(callsWhenOpened);
    }
}
