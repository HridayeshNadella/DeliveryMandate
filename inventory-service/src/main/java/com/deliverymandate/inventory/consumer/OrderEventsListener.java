package com.deliverymandate.inventory.consumer;

import com.deliverymandate.events.OrderCancelled;
import com.deliverymandate.events.OrderPlaced;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class OrderEventsListener {

    private final OrderEventProcessor processor;
    private final ObjectMapper objectMapper;

    public OrderEventsListener(OrderEventProcessor processor, ObjectMapper objectMapper) {
        this.processor = processor;
        this.objectMapper = objectMapper;
    }

    // 3 consumer threads; order-events has 3 partitions. Events without the header predate it and are OrderPlaced.
    @KafkaListener(topics = "${app.kafka.topic.order-events}", concurrency = "3")
    public void onOrderEvent(String payload, @Header(name = "eventType", required = false) byte[] eventType) throws Exception {
        String type = eventType == null ? "OrderPlaced" : new String(eventType, StandardCharsets.UTF_8);
        switch (type) {
            case "OrderPlaced" -> processor.process(objectMapper.readValue(payload, OrderPlaced.class));
            case "OrderCancelled" -> processor.processCancelled(objectMapper.readValue(payload, OrderCancelled.class));
            default -> { /* other event types on this topic are not ours */ }
        }
    }
}
