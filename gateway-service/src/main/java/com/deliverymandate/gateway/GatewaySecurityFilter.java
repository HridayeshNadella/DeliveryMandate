package com.deliverymandate.gateway;

import com.deliverymandate.jwt.AuthenticatedUser;
import com.deliverymandate.jwt.JwtTokens;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

@Component
public class GatewaySecurityFilter implements GlobalFilter, Ordered {

    static final String USER_ID = "X-User-Id";
    static final String USER_ROLE = "X-User-Role";
    static final String REQUEST_ID = "X-Request-Id";

    private final JwtTokens tokens;

    public GatewaySecurityFilter(JwtTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        SecurityPolicy.Access required = SecurityPolicy.required(request.getMethod(), request.getURI().getPath());
        Optional<AuthenticatedUser> user = bearer(request).flatMap(tokens::verify);

        if (required != SecurityPolicy.Access.PUBLIC && user.isEmpty()) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        if (required == SecurityPolicy.Access.ADMIN && !"ADMIN".equals(user.get().role())) {
            return reject(exchange, HttpStatus.FORBIDDEN, "Admin role required");
        }

        if (required == SecurityPolicy.Access.OWNER && !"OWNER".equals(user.get().role()) && !"ADMIN".equals(user.get().role())) {
            return reject(exchange, HttpStatus.FORBIDDEN, "Shop owner role required");
        }
        String requestId = Optional.ofNullable(request.getHeaders().getFirst(REQUEST_ID))
                .filter(s -> s.matches("[A-Za-z0-9-]{1,64}"))
                .orElse(UUID.randomUUID().toString().substring(0, 8));
        ServerHttpRequest mutated = request.mutate().headers(h -> {
            // Never trust identity headers from outside: drop whatever the client sent, then set from the verified token.
            h.remove(USER_ID);
            h.remove(USER_ROLE);
            h.set(REQUEST_ID, requestId);
            user.ifPresent(u -> {
                h.set(USER_ID, u.userId().toString());
                h.set(USER_ROLE, u.role());
            });
        }).build();
        // beforeCommit + set(): replaces any copy the upstream service already echoed, so the header appears exactly once.
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(REQUEST_ID, requestId);
            return Mono.empty();
        });
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    private static Optional<String> bearer(ServerHttpRequest request) {
        String h = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        return h != null && h.regionMatches(true, 0, "Bearer ", 0, 7) ? Optional.of(h.substring(7).trim()) : Optional.empty();
    }

    private static Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, String message) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED) {
            response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        String json = "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase() + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + message + "\"}";
        DataBuffer buf = response.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buf));
    }
}
