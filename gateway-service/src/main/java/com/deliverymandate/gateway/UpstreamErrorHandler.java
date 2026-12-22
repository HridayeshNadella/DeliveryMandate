package com.deliverymandate.gateway;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;

/** A service that is down or too slow is the caller's 503/504, not a gateway 500. Everything else falls through. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class UpstreamErrorHandler implements WebExceptionHandler {

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        HttpStatus status = classify(ex);
        if (status == null || exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }
        var response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String detail = status == HttpStatus.GATEWAY_TIMEOUT ? "Upstream service timed out" : "Upstream service unavailable";
        String json = "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase() + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail + "\"}";
        DataBuffer buf = response.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buf));
    }

    static HttpStatus classify(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConnectException || t.getClass().getName().endsWith("AnnotatedConnectException")
                    || t instanceof java.net.UnknownHostException) {
                return HttpStatus.SERVICE_UNAVAILABLE;
            }
            if (t instanceof TimeoutException || t.getClass().getName().contains("ReadTimeout")) {
                return HttpStatus.GATEWAY_TIMEOUT;
            }
        }
        return null;
    }
}
