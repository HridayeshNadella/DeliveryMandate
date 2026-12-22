package com.deliverymandate.inventory.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sweeps the outbox table on a fixed schedule and publishes unsent rows to Kafka.
 * <p>
 * All rows in a batch are sent concurrently ({@link KafkaTemplate#send} returns a
 * {@link CompletableFuture} immediately, it doesn't block per-send), and only once
 * every send in the batch has settled do we look at which ones Kafka actually
 * acknowledged. Only those get marked sent; anything that failed or timed out is
 * left alone and retried on the next poll. This ordering is what makes the
 * pattern correct: marking a row sent before Kafka has acked it would mean a
 * crash between those two steps silently loses the event.
 */
@Component
public class OutboxPoller {

    private static final Logger log = LoggerFactory.getLogger(OutboxPoller.class);

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final int batchSize;
    private final String inventoryEventsTopic;

    public OutboxPoller(OutboxRepository outboxRepository,
                         KafkaTemplate<String, String> kafkaTemplate,
                         @Value("${app.outbox.batch-size:50}") int batchSize,
                         @Value("${app.kafka.topic.inventory-events}") String inventoryEventsTopic) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.batchSize = batchSize;
        this.inventoryEventsTopic = inventoryEventsTopic;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-fixed-delay-ms:1000}")
    @Transactional
    public void publishUnsentEvents() {
        List<OutboxEvent> unsent = outboxRepository.findUnsentForUpdate(PageRequest.of(0, batchSize));
        if (unsent.isEmpty()) {
            return;
        }

        // Fire every send in the batch without waiting in between -- this is the
        // concurrency win: batchSize in-flight requests to the broker instead of
        // batchSize sequential round trips.
        Map<OutboxEvent, CompletableFuture<?>> inFlight = new java.util.LinkedHashMap<>();
        for (OutboxEvent event : unsent) {
            // Keyed by aggregateId (the orderId) so every event for one order lands
            // on the same Kafka partition and consumers see them in order.
            String key = event.getAggregateId().toString();
            inFlight.put(event, kafkaTemplate.send(new org.apache.kafka.clients.producer.ProducerRecord<>(
                    inventoryEventsTopic, null, key, event.getPayload(),
                    java.util.List.of(new org.apache.kafka.common.header.internals.RecordHeader(
                            "eventType", event.getEventType().getBytes(java.nio.charset.StandardCharsets.UTF_8))))));
        }

        // Block this poller thread (not any web request thread) until the whole
        // batch has settled, with a bound so one stuck broker call can't wedge
        // every future poll indefinitely.
        CompletableFuture<?> all = CompletableFuture.allOf(inFlight.values().toArray(new CompletableFuture[0]));
        try {
            all.get(30, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log.warn("Outbox batch of {} did not fully settle within 30s; unsettled rows stay unsent", unsent.size());
        } catch (Exception e) {
            log.warn("Outbox batch wait interrupted: {}", e.getMessage());
        }

        List<OutboxEvent> toMarkSent = new ArrayList<>();
        for (Map.Entry<OutboxEvent, CompletableFuture<?>> entry : inFlight.entrySet()) {
            OutboxEvent event = entry.getKey();
            CompletableFuture<?> future = entry.getValue();
            event.incrementAttempts();

            if (future.isDone() && !future.isCompletedExceptionally()) {
                event.markSent();
                toMarkSent.add(event);
            } else {
                log.error("Outbox event {} not confirmed by Kafka (attempt {}); will retry next poll",
                        event.getId(), event.getAttempts());
            }
        }

        // Persist attempt counts for everything, sentAt only for what actually succeeded.
        outboxRepository.saveAll(unsent);
        log.debug("Outbox poll: {}/{} events confirmed sent", toMarkSent.size(), unsent.size());
    }
}
