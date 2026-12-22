package com.deliverymandate.order.service;

import java.math.BigDecimal;

public class InsufficientBalanceException extends RuntimeException {
    public InsufficientBalanceException(BigDecimal shortBy) {
        super("Not enough money in your wallet. Add " + shortBy.toPlainString() + " more.");
    }
}
