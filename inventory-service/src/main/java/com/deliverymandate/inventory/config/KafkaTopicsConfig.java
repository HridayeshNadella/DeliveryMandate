package com.deliverymandate.inventory.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicsConfig {

    /** 3 partitions so inventory-service's 3 listener threads can all get work. Keyed by orderId. */
    @Bean
    NewTopic orderEventsTopic(@Value("${app.kafka.topic.order-events}") String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic inventoryEventsTopic(@Value("${app.kafka.topic.inventory-events}") String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }
}
