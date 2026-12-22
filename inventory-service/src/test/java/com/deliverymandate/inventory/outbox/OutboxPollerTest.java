package com.deliverymandate.inventory.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxPollerTest {

    private OutboxRepository repo;
    private KafkaTemplate<String, String> kafka;
    private OutboxPoller poller;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        repo = mock(OutboxRepository.class);
        kafka = mock(KafkaTemplate.class);
        poller = new OutboxPoller(repo, kafka, 50, "inventory-events");
    }

    @Test
    @SuppressWarnings("unchecked")
    void marksSentOnlyWhenAckedAndTagsEventTypeHeaderAndKey() {
        OutboxEvent ok = new OutboxEvent("Inventory", UUID.randomUUID(), "OutOfStock", "{}");
        OutboxEvent failed = new OutboxEvent("Inventory", UUID.randomUUID(), "InventoryUpdated", "{}");
        when(repo.findUnsentForUpdate(any(Pageable.class))).thenReturn(List.of(ok, failed));
        when(kafka.send(any(ProducerRecord.class))).thenAnswer(inv -> {
            ProducerRecord<String, String> r = inv.getArgument(0);
            return r.key().equals(ok.getAggregateId().toString())
                    ? CompletableFuture.completedFuture(mock(SendResult.class))
                    : CompletableFuture.failedFuture(new RuntimeException("broker down"));
        });

        poller.publishUnsentEvents();

        assertThat(ok.getSentAt()).isNotNull();
        assertThat(failed.getSentAt()).isNull();
        assertThat(failed.getAttempts()).isEqualTo(1);

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka, org.mockito.Mockito.times(2)).send(sent.capture());
        ProducerRecord<String, String> first = sent.getAllValues().stream()
                .filter(r -> r.key().equals(ok.getAggregateId().toString())).findFirst().orElseThrow();
        assertThat(first.topic()).isEqualTo("inventory-events");
        assertThat(new String(first.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8))
                .isEqualTo("OutOfStock");
    }
}
