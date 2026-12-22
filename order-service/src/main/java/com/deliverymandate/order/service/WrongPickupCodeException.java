package com.deliverymandate.order.service;

public class WrongPickupCodeException extends RuntimeException {
    public WrongPickupCodeException() {
        super("That OTP doesn't match this order");
    }
}
