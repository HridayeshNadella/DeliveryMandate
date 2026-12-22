package com.deliverymandate.notification.service;

import com.deliverymandate.events.InventoryUpdated;
import com.deliverymandate.events.OutOfStock;
import com.deliverymandate.notification.domain.NotificationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Turns an inventory event into a stored + delivered notification, exactly once per eventId in the
 * database. The insert and the send share one transaction: if delivery throws, the insert rolls back
 * and Kafka redelivers, so delivery is at-least-once (a customer may rarely get a duplicate message
 * if a crash lands between a successful send and the commit) but never silently lost.
 */
@Service
public class NotificationHandler {

    private static final Logger log = LoggerFactory.getLogger(NotificationHandler.class);

    private final NotificationRepository repository;
    private final NotificationSender sender;
    private final ObjectMapper mapper;

    public NotificationHandler(NotificationRepository repository, NotificationSender sender, ObjectMapper mapper) {
        this.repository = repository;
        this.sender = sender;
        this.mapper = mapper;
    }

    @Transactional
    public void handle(String eventType, String payload) throws JsonProcessingException {
        switch (eventType) {
            case "InventoryUpdated" -> {
                InventoryUpdated e = mapper.readValue(payload, InventoryUpdated.class);
                record(e.eventId(), e.orderId(), e.customerId(), eventType,
                        "Good news! Your order " + shortId(e.orderId()) + " is placed. You can cancel it for 3 minutes.");
            }
            case "OutOfStock" -> {
                OutOfStock e = mapper.readValue(payload, OutOfStock.class);
                record(e.eventId(), e.orderId(), e.customerId(), eventType,
                        "Sorry, your order " + shortId(e.orderId()) + " could not be fulfilled: "
                                + e.unavailableProductIds().size() + " item(s) are out of stock.");
            }
            default -> log.warn("Ignoring unknown inventory event type {}", eventType);
        }
    }

    private void record(UUID eventId, UUID orderId, UUID customerId, String type, String message) {
        int inserted = repository.insertIfAbsent(UUID.randomUUID(), eventId, orderId, customerId, type, message);
        if (inserted == 0) {
            log.info("Duplicate {} event {} ignored", type, eventId);
            return;
        }
        sender.send(customerId, message);
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}
