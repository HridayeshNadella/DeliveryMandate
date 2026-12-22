package com.deliverymandate.order.consumer;

import com.deliverymandate.events.InventoryUpdated;
import com.deliverymandate.events.OutOfStock;
import com.deliverymandate.order.service.OrderService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

/** Closes the loop: moves orders out of AWAITING_INVENTORY based on inventory-service's result. */
@Component
public class InventoryEventsListener {

    private static final Logger log = LoggerFactory.getLogger(InventoryEventsListener.class);

    private final OrderService orderService;
    private final ObjectMapper objectMapper;

    public InventoryEventsListener(OrderService orderService, ObjectMapper objectMapper) {
        this.orderService = orderService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "${app.kafka.topic.inventory-events}", concurrency = "3")
    public void onInventoryEvent(String payload, @Header("eventType") byte[] eventType) throws Exception {
        String type = new String(eventType, java.nio.charset.StandardCharsets.UTF_8);
        switch (type) {
            case "InventoryUpdated" ->
                    orderService.applyInventoryResult(objectMapper.readValue(payload, InventoryUpdated.class).orderId(), true);
            case "OutOfStock" ->
                    orderService.applyInventoryResult(objectMapper.readValue(payload, OutOfStock.class).orderId(), false);
            default -> log.warn("Ignoring unknown inventory event type {}", type);
        }
    }
}
