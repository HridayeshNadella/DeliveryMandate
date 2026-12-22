package com.deliverymandate.order.service;

public class MixedShopsException extends RuntimeException {
    public MixedShopsException() {
        super("An order can only hold items from one shop");
    }
}
