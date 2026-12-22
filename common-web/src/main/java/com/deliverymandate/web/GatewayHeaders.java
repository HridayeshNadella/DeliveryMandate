package com.deliverymandate.web;

/** Headers set by the gateway after it validates the JWT. Downstream services trust them (internal network only). */
public final class GatewayHeaders {
    public static final String USER_ID = "X-User-Id";
    public static final String USER_ROLE = "X-User-Role";
    public static final String REQUEST_ID = "X-Request-Id";

    private GatewayHeaders() {
    }
}
