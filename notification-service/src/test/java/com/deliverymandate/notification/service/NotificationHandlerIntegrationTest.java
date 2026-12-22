package com.deliverymandate.notification.service;

import com.deliverymandate.events.InventoryUpdated;
import com.deliverymandate.events.OutOfStock;
import com.deliverymandate.notification.PostgresTestSupport;
import com.deliverymandate.notification.domain.Notification;
import com.deliverymandate.notification.domain.NotificationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
class NotificationHandlerIntegrationTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
    }

    @SpyBean NotificationSender sender;
    @Autowired NotificationHandler handler;
    @Autowired NotificationRepository repository;
    @Autowired ObjectMapper mapper;

    private String confirmed(UUID eventId, UUID orderId, UUID customerId) throws Exception {
        return mapper.writeValueAsString(new InventoryUpdated(eventId, orderId, customerId, List.of(), Instant.now()));
    }

    @Test
    void confirmedOrderCreatesAndSendsOneNotification() throws Exception {
        UUID customer = UUID.randomUUID(), order = UUID.randomUUID();

        handler.handle("InventoryUpdated", confirmed(UUID.randomUUID(), order, customer));

        List<Notification> stored = repository.findByOrderIdOrderByCreatedAtDesc(order);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getCustomerId()).isEqualTo(customer);
        assertThat(stored.get(0).getMessage()).contains("placed");
        verify(sender).send(any(), any());
    }

    @Test
    void outOfStockCreatesApologyMentioningItemCount() throws Exception {
        UUID customer = UUID.randomUUID(), order = UUID.randomUUID();
        String payload = mapper.writeValueAsString(new OutOfStock(UUID.randomUUID(), order, customer,
                List.of(UUID.randomUUID(), UUID.randomUUID()), Instant.now()));

        handler.handle("OutOfStock", payload);

        assertThat(repository.findByCustomerIdOrderByCreatedAtDesc(customer))
                .singleElement()
                .satisfies(n -> assertThat(n.getMessage()).contains("2 item(s) are out of stock"));
    }

    @Test
    void duplicateEventIsNotifiedOnlyOnce() throws Exception {
        UUID eventId = UUID.randomUUID(), order = UUID.randomUUID();
        String payload = confirmed(eventId, order, UUID.randomUUID());
        org.mockito.Mockito.clearInvocations(sender);

        handler.handle("InventoryUpdated", payload);
        handler.handle("InventoryUpdated", payload);
        handler.handle("InventoryUpdated", payload);

        assertThat(repository.findByOrderIdOrderByCreatedAtDesc(order)).hasSize(1);
        verify(sender, times(1)).send(any(), any());
    }

    @Test
    void failedDeliveryRollsBackSoRedeliveryCanRetry() throws Exception {
        UUID eventId = UUID.randomUUID(), order = UUID.randomUUID();
        String payload = confirmed(eventId, order, UUID.randomUUID());
        doThrow(new IllegalStateException("smtp down")).doCallRealMethod().when(sender).send(any(), any());

        assertThatThrownBy(() -> handler.handle("InventoryUpdated", payload)).isInstanceOf(IllegalStateException.class);
        assertThat(repository.findByOrderIdOrderByCreatedAtDesc(order)).as("rolled back").isEmpty();

        handler.handle("InventoryUpdated", payload); // Kafka redelivery
        assertThat(repository.findByOrderIdOrderByCreatedAtDesc(order)).hasSize(1);
    }

    @Test
    void unknownEventTypeIsIgnored() throws Exception {
        long before = repository.count();
        handler.handle("SomethingElse", "{}");
        assertThat(repository.count()).isEqualTo(before);
    }
}
