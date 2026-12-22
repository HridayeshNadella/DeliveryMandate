package com.deliverymandate.notification.service;

import java.util.UUID;

/** Delivery channel seam: swap the logging implementation for email/SMS/push without touching the handler. */
public interface NotificationSender {
    void send(UUID customerId, String message);
}
