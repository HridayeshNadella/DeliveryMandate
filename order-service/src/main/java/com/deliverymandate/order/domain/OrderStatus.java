package com.deliverymandate.order.domain;

public enum OrderStatus {
    CREATED,
    AWAITING_INVENTORY,
    CONFIRMED,
    /** Cancel window is over: the shop has the order and has been paid, the customer has an OTP. */
    ACCEPTED,
    /** The shop says it can be collected. */
    READY,
    SERVED,
    OUT_OF_STOCK,
    CANCELLED
}
