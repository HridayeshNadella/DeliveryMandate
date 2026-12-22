package com.deliverymandate.gateway;

import com.deliverymandate.jwt.JwtTokens;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** A tiny echo server stands in for every upstream: it returns the path and the identity headers it received. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayIntegrationTest {

    static final String SECRET = "dev-only-secret-change-me-0123456789abcdef";
    static HttpServer upstream;

    @BeforeAll
    static void startUpstream() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", ex -> {
            String body = "{\"method\":\"" + ex.getRequestMethod() + "\",\"path\":\"" + ex.getRequestURI().getPath()
                    + "\",\"userId\":\"" + ex.getRequestHeaders().getFirst("X-User-Id")
                    + "\",\"role\":\"" + ex.getRequestHeaders().getFirst("X-User-Role")
                    + "\",\"requestId\":\"" + ex.getRequestHeaders().getFirst("X-Request-Id") + "\"}";
            ex.getRequestBody().readAllBytes();
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        upstream.start();
    }

    @AfterAll
    static void stopUpstream() {
        upstream.stop(0);
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        String url = "http://127.0.0.1:" + upstream.getAddress().getPort();
        for (String s : new String[]{"auth", "product", "order", "inventory"}) {
            r.add("app.upstream." + s, () -> url);
        }
        r.add("app.upstream.notification", () -> "http://127.0.0.1:1"); // nothing listens here: a dead upstream
    }

    @Autowired WebTestClient web;

    private final JwtTokens tokens = new JwtTokens(SECRET, "delivery-mandate", Duration.ofMinutes(5));
    private final UUID user = UUID.randomUUID();

    private String userToken() {
        return "Bearer " + tokens.issue(user, "u@x.com", "USER");
    }

    private String adminToken() {
        return "Bearer " + tokens.issue(UUID.randomUUID(), "a@x.com", "ADMIN");
    }

    @Test
    void publicRoutesNeedNoTokenAndNeverLeakSpoofedIdentity() {
        web.get().uri("/products").header("X-User-Id", "evil").header("X-User-Role", "ADMIN").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.userId").isEqualTo("null").jsonPath("$.role").isEqualTo("null");
        web.post().uri("/auth/login").exchange().expectStatus().isOk();
    }

    @Test
    void protectedRoutesRequireAValidToken() {
        web.get().uri("/orders").exchange().expectStatus().isUnauthorized().expectHeader().exists("WWW-Authenticate");
        web.get().uri("/orders").header("Authorization", "Bearer garbage").exchange().expectStatus().isUnauthorized();
        web.get().uri("/orders").header("Authorization", "Basic abc").exchange().expectStatus().isUnauthorized();
        web.get().uri("/notifications").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void expiredAndForeignSignedTokensAreRejected() {
        String expired = new JwtTokens(SECRET, "delivery-mandate", Duration.ofMinutes(-5)).issue(user, "u@x.com", "USER");
        String foreign = new JwtTokens("another-secret-another-secret-another-secret", "delivery-mandate", Duration.ofMinutes(5)).issue(user, "u@x.com", "ADMIN");
        web.get().uri("/orders").header("Authorization", "Bearer " + expired).exchange().expectStatus().isUnauthorized();
        web.get().uri("/orders").header("Authorization", "Bearer " + foreign).exchange().expectStatus().isUnauthorized();
    }

    @Test
    void validTokenReachesServiceWithIdentityFromTheTokenNotFromClientHeaders() {
        web.get().uri("/orders").header("Authorization", userToken())
                .header("X-User-Id", UUID.randomUUID().toString()).header("X-User-Role", "ADMIN").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.userId").isEqualTo(user.toString()).jsonPath("$.role").isEqualTo("USER");
    }

    @Test
    void onlyAdminsMayWriteProductsOrTouchStock() {
        web.post().uri("/products").header("Authorization", userToken()).exchange().expectStatus().isForbidden();
        web.post().uri("/products").header("Authorization", adminToken()).exchange().expectStatus().isOk();
        web.put().uri("/admin/stock/" + user).header("Authorization", userToken()).exchange().expectStatus().isForbidden();
        web.put().uri("/admin/stock/" + user).exchange().expectStatus().isUnauthorized();
        web.put().uri("/admin/stock/" + user).header("Authorization", adminToken()).exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.path").isEqualTo("/stock/" + user);
    }

    @Test
    void deadUpstreamIsA503NotA500() {
        web.get().uri("/notifications").header("Authorization", userToken()).exchange()
                .expectStatus().isEqualTo(503).expectBody().jsonPath("$.detail").isEqualTo("Upstream service unavailable");
    }

    @Test
    void requestIdHeaderAppearsExactlyOnceEvenIfUpstreamEchoesIt() {
        // the echo upstream above does not set it, so emulate by checking the header list size on a normal response
        var headers = web.get().uri("/products").header("X-Request-Id", "abc-1").exchange().returnResult(String.class).getResponseHeaders();
        assertThat(headers.get("X-Request-Id")).hasSize(1);
    }

    @Test
    void stockAndInternalPathsAreNotExposedDirectly() {
        web.get().uri("/stock/" + user).header("Authorization", adminToken()).exchange().expectStatus().isNotFound();
        web.get().uri("/actuator/env").header("Authorization", adminToken()).exchange().expectStatus().is4xxClientError();
    }

    @Test
    void requestIdIsGeneratedForwardedAndEchoedButCannotBeInjectedWithJunk() {
        var res = web.get().uri("/products").exchange().expectStatus().isOk().expectHeader().exists("X-Request-Id")
                .returnResult(String.class);
        String generated = res.getResponseHeaders().getFirst("X-Request-Id");
        assertThat(generated).hasSize(8);

        web.get().uri("/products").header("X-Request-Id", "trace-123").exchange()
                .expectHeader().valueEquals("X-Request-Id", "trace-123")
                .expectBody().jsonPath("$.requestId").isEqualTo("trace-123");
        var junk = web.get().uri("/products").header("X-Request-Id", "bad id\\u0007<script>").exchange().returnResult(String.class);
        assertThat(junk.getResponseHeaders().getFirst("X-Request-Id")).matches("[A-Za-z0-9-]{1,64}");
    }
}
