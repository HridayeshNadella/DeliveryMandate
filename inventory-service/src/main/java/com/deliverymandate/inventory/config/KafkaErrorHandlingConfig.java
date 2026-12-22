package com.deliverymandate.inventory.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * A record that keeps failing is retried a few times, then published to "&lt;topic&gt;.DLT" (same
 * partition) instead of being silently skipped, so it can be inspected and replayed.
 * Boot wires this CommonErrorHandler bean into every @KafkaListener container.
 */
@Configuration
public class KafkaErrorHandlingConfig {

    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3L));
    }

    @Bean
    NewTopic orderEventsDlt(@Value("${app.kafka.topic.order-events}") String name) {
        return TopicBuilder.name(name + ".DLT").partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic inventoryEventsDlt(@Value("${app.kafka.topic.inventory-events}") String name) {
        return TopicBuilder.name(name + ".DLT").partitions(3).replicas(1).build();
    }
}
