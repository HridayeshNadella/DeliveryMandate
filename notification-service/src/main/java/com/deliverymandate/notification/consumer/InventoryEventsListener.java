package com.deliverymandate.notification.consumer;

import com.deliverymandate.notification.service.NotificationHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
public class InventoryEventsListener {

    private final NotificationHandler handler;

    public InventoryEventsListener(NotificationHandler handler) {
        this.handler = handler;
    }

    @KafkaListener(topics = "${app.kafka.topic.inventory-events}", concurrency = "3")
    public void onInventoryEvent(String payload, @Header("eventType") byte[] eventType) throws Exception {
        handler.handle(new String(eventType, StandardCharsets.UTF_8), payload);
    }
}
