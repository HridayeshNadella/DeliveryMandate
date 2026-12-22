package com.deliverymandate.order.service;

public class ShopClosedException extends RuntimeException {
    public ShopClosedException() {
        super("This shop is not taking orders right now");
    }
}
