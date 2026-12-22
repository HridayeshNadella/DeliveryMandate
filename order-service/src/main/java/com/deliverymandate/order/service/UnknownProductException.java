package com.deliverymandate.order.service;

import java.util.Collection;
import java.util.UUID;

public class UnknownProductException extends RuntimeException {
    public UnknownProductException(Collection<UUID> ids) {
        super("Unknown or unavailable product(s): " + ids);
    }
}
