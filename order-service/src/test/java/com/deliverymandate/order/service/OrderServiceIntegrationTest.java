package com.deliverymandate.order.service;

import com.deliverymandate.events.OrderCancelled;
import com.deliverymandate.events.OrderPlaced;
import com.deliverymandate.order.PostgresTestSupport;
import com.deliverymandate.order.api.CreateOrderRequest;
import com.deliverymandate.order.client.ProductClient;
import com.deliverymandate.order.domain.IllegalOrderStateException;
import com.deliverymandate.order.domain.Order;
import com.deliverymandate.order.domain.OrderStatus;
import com.deliverymandate.order.outbox.OutboxCleaner;
import com.deliverymandate.order.outbox.OutboxPoller;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
class OrderServiceIntegrationTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
        r.add("app.orders.release-interval-ms", () -> "3600000"); // tests release orders explicitly
    }

    @MockBean OutboxPoller poller; // keep outbox rows unsent so tests can inspect them
    @MockBean ProductClient products;

    @Autowired OrderService orderService;
    @Autowired StuckOrderSweeper sweeper;
    @Autowired OutboxCleaner cleaner;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired WalletService wallet;

    @org.junit.jupiter.api.BeforeEach
    void fund() {
        wallet.credit(customer.toString(), new BigDecimal("1000"));
    }

    private final UUID customer = UUID.randomUUID();

    private Order place(int qty, String serverPrice) {
        UUID product = UUID.randomUUID();
        when(products.lookup(any())).thenReturn(Map.of(product, com.deliverymandate.order.TestShop.info(serverPrice)));
        return orderService.placeOrder(customer, new CreateOrderRequest(List.of(new CreateOrderRequest.Item(product, qty))));
    }

    private List<String> eventTypes(UUID orderId) {
        return jdbc.queryForList("select event_type from outbox_event where aggregate_id = ? order by created_at", String.class, orderId);
    }

    @Test
    void placeOrderUsesServerSidePricesAndWritesOutboxAtomically() throws Exception {
        Order order = place(3, "2.50");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.AWAITING_INVENTORY);
        assertThat(order.getTotalAmount()).isEqualByComparingTo("7.50");
        assertThat(order.getCustomerId()).isEqualTo(customer);

        Map<String, Object> row = jdbc.queryForMap(
                "select event_type, payload, sent_at from outbox_event where aggregate_id = ?", order.getId());
        assertThat(row.get("event_type")).isEqualTo("OrderPlaced");
        assertThat(row.get("sent_at")).isNull();
        OrderPlaced event = mapper.readValue((String) row.get("payload"), OrderPlaced.class);
        assertThat(event.orderId()).isEqualTo(order.getId());
        assertThat(event.customerId()).isEqualTo(customer);
        assertThat(event.totalAmount()).isEqualByComparingTo("7.50");
    }

    @Test
    void unknownProductRejectsOrderAndWritesNothing() {
        UUID known = UUID.randomUUID(), unknown = UUID.randomUUID();
        when(products.lookup(any())).thenReturn(Map.of(known, com.deliverymandate.order.TestShop.info("1.00")));
        long before = jdbc.queryForObject("select count(*) from orders", Long.class);

        assertThatThrownBy(() -> orderService.placeOrder(customer, new CreateOrderRequest(List.of(
                new CreateOrderRequest.Item(known, 1), new CreateOrderRequest.Item(unknown, 1)))))
                .isInstanceOf(UnknownProductException.class).hasMessageContaining(unknown.toString());
        assertThat(jdbc.queryForObject("select count(*) from orders", Long.class)).isEqualTo(before);
    }

    @Test
    void productServiceOutagePropagatesAndWritesNothing() {
        when(products.lookup(any())).thenThrow(new ProductServiceUnavailableException("down", null));
        long before = jdbc.queryForObject("select count(*) from orders", Long.class);
        assertThatThrownBy(() -> orderService.placeOrder(customer, new CreateOrderRequest(
                List.of(new CreateOrderRequest.Item(UUID.randomUUID(), 1)))))
                .isInstanceOf(ProductServiceUnavailableException.class);
        assertThat(jdbc.queryForObject("select count(*) from orders", Long.class)).isEqualTo(before);
    }

    @Test
    void inventoryResultIsIdempotentAndOnlyAppliesToAwaitingOrders() {
        UUID id = place(1, "1.00").getId();

        orderService.applyInventoryResult(id, true);
        assertThat(orderService.getOrder(id).getStatus()).isEqualTo(OrderStatus.CONFIRMED);

        orderService.applyInventoryResult(id, true);   // duplicate delivery
        orderService.applyInventoryResult(id, false);  // late contradictory result must not flip it
        assertThat(orderService.getOrder(id).getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void outOfStockResultMovesOrderToOutOfStock() {
        UUID id = place(1, "1.00").getId();
        orderService.applyInventoryResult(id, false);
        assertThat(orderService.getOrder(id).getStatus()).isEqualTo(OrderStatus.OUT_OF_STOCK);
    }

    @Test
    void unknownOrderThrowsNotFound() {
        assertThatThrownBy(() -> orderService.getOrder(UUID.randomUUID())).isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void cancelQueuesOrderCancelledEventOnceAndIsIdempotent() throws Exception {
        UUID id = place(1, "1.00").getId();
        orderService.applyInventoryResult(id, true);

        assertThat(orderService.cancel(id, "CANCELLED_BY_CUSTOMER").getStatus()).isEqualTo(OrderStatus.CANCELLED);
        orderService.cancel(id, "CANCELLED_BY_CUSTOMER");

        assertThat(eventTypes(id)).containsExactly("OrderPlaced", "OrderCancelled");
        String payload = jdbc.queryForObject("select payload from outbox_event where aggregate_id = ? and event_type = 'OrderCancelled'", String.class, id);
        OrderCancelled event = mapper.readValue(payload, OrderCancelled.class);
        assertThat(event.orderId()).isEqualTo(id);
        assertThat(event.reason()).isEqualTo("CANCELLED_BY_CUSTOMER");
    }

    @Test
    void outOfStockOrderCannotBeCancelled() {
        UUID id = place(1, "1.00").getId();
        orderService.applyInventoryResult(id, false);
        assertThatThrownBy(() -> orderService.cancel(id, "x")).isInstanceOf(IllegalOrderStateException.class);
    }

    @Test
    void lateInventoryConfirmationDoesNotResurrectACancelledOrder() {
        UUID id = place(1, "1.00").getId();
        orderService.cancel(id, "x");
        orderService.applyInventoryResult(id, true);
        assertThat(orderService.getOrder(id).getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void sweeperCancelsOnlyOldAwaitingOrdersAndQueuesCancelEvents() {
        UUID old = place(1, "1.00").getId();
        UUID fresh = place(1, "1.00").getId();
        UUID oldButConfirmed = place(1, "1.00").getId();
        orderService.applyInventoryResult(oldButConfirmed, true);
        jdbc.update("update orders set created_at = now() - interval '1 hour' where id in (?, ?)", old, oldButConfirmed);

        sweeper.sweep();

        assertThat(orderService.getOrder(old).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(eventTypes(old)).contains("OrderCancelled");
        assertThat(orderService.getOrder(fresh).getStatus()).isEqualTo(OrderStatus.AWAITING_INVENTORY);
        assertThat(orderService.getOrder(oldButConfirmed).getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void cleanerDeletesOnlyOldSentRows() {
        UUID agg = UUID.randomUUID();
        jdbc.update("insert into outbox_event(id,aggregate_type,aggregate_id,event_type,payload,sent_at) values (?,?,?,?,?,now() - interval '30 days')",
                UUID.randomUUID(), "Order", agg, "OrderPlaced", "{}");
        jdbc.update("insert into outbox_event(id,aggregate_type,aggregate_id,event_type,payload,sent_at) values (?,?,?,?,?,now())",
                UUID.randomUUID(), "Order", agg, "OrderPlaced", "{}");
        jdbc.update("insert into outbox_event(id,aggregate_type,aggregate_id,event_type,payload) values (?,?,?,?,?)",
                UUID.randomUUID(), "Order", agg, "OrderPlaced", "{}");

        int removed = cleaner.purgeOlderThan(Instant.now().minusSeconds(7 * 86400));

        assertThat(removed).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from outbox_event where aggregate_id = ?", Long.class, agg)).isEqualTo(2);
    }
}
