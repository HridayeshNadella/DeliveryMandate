package com.deliverymandate.inventory.consumer;

import com.deliverymandate.events.OrderCancelled;
import com.deliverymandate.events.OrderPlaced;
import com.deliverymandate.inventory.PostgresTestSupport;
import com.deliverymandate.inventory.domain.Stock;
import com.deliverymandate.inventory.domain.StockRepository;
import com.deliverymandate.inventory.outbox.OutboxPoller;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class OrderEventProcessorIntegrationTest {

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        PostgresTestSupport.register(r);
    }

    @MockBean
    OutboxPoller poller; // outbox rows stay unsent so we can assert on them

    @Autowired OrderEventProcessor processor;
    @Autowired StockRepository stock;
    @Autowired JdbcTemplate jdbc;

    private UUID seed(int available) {
        UUID id = UUID.randomUUID();
        stock.save(new Stock(id, available));
        return id;
    }

    private int available(UUID product) {
        return stock.findAvailable(product);
    }

    private OrderPlaced order(UUID eventId, UUID orderId, OrderPlaced.Item... items) {
        return new OrderPlaced(eventId, orderId, UUID.randomUUID(), List.of(items), BigDecimal.TEN, Instant.now());
    }

    private OrderPlaced.Item item(UUID product, int qty) {
        return new OrderPlaced.Item(product, qty, BigDecimal.ONE);
    }

    private List<String> outcomes(UUID orderId) {
        return jdbc.queryForList("select event_type from outbox_event where aggregate_id = ?", String.class, orderId);
    }

    @Test
    void reservesStockAndEnqueuesInventoryUpdated() {
        UUID p1 = seed(10), p2 = seed(4);
        UUID orderId = UUID.randomUUID();

        processor.process(order(UUID.randomUUID(), orderId, item(p1, 3), item(p2, 4)));

        assertThat(available(p1)).isEqualTo(7);
        assertThat(available(p2)).isEqualTo(0);
        assertThat(outcomes(orderId)).containsExactly("InventoryUpdated");
    }

    @Test
    void partialFailureReleasesWhatWasReservedAndEnqueuesOutOfStock() {
        UUID enough = seed(10), scarce = seed(1);
        UUID orderId = UUID.randomUUID();

        processor.process(order(UUID.randomUUID(), orderId, item(enough, 4), item(scarce, 5)));

        assertThat(available(enough)).as("reservation compensated").isEqualTo(10);
        assertThat(available(scarce)).isEqualTo(1);
        assertThat(outcomes(orderId)).containsExactly("OutOfStock");
    }

    @Test
    void unknownProductIsTreatedAsOutOfStock() {
        UUID orderId = UUID.randomUUID();
        processor.process(order(UUID.randomUUID(), orderId, item(UUID.randomUUID(), 1)));
        assertThat(outcomes(orderId)).containsExactly("OutOfStock");
    }

    @Test
    void duplicateEventIdIsProcessedOnlyOnce() {
        UUID p = seed(10);
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        OrderPlaced event = order(eventId, orderId, item(p, 2));

        processor.process(event);
        processor.process(event);
        processor.process(event);

        assertThat(available(p)).as("decremented once, not three times").isEqualTo(8);
        assertThat(outcomes(orderId)).hasSize(1);
    }

    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        UUID p = seed(5);
        int orders = 20;
        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Callable<UUID>> tasks = new ArrayList<>();
        for (int i = 0; i < orders; i++) {
            tasks.add(() -> {
                UUID orderId = UUID.randomUUID();
                processor.process(order(UUID.randomUUID(), orderId, item(p, 1)));
                return orderId;
            });
        }
        List<UUID> ids = new ArrayList<>();
        for (Future<UUID> f : pool.invokeAll(tasks)) {
            ids.add(f.get());
        }
        pool.shutdown();

        long confirmed = ids.stream().filter(id -> outcomes(id).contains("InventoryUpdated")).count();
        long rejected = ids.stream().filter(id -> outcomes(id).contains("OutOfStock")).count();
        assertThat(confirmed).isEqualTo(5);
        assertThat(rejected).isEqualTo(15);
        assertThat(available(p)).isZero();
    }

    @Test
    void concurrentMultiItemOrdersCompensateCorrectly() throws Exception {
        UUID plenty = seed(3), scarce = seed(3); // each order wants 1 plenty + 2 scarce -> only 1 can fully succeed
        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Callable<UUID>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> {
                UUID orderId = UUID.randomUUID();
                processor.process(order(UUID.randomUUID(), orderId, item(plenty, 1), item(scarce, 2)));
                return orderId;
            });
        }
        List<UUID> ids = new ArrayList<>();
        for (Future<UUID> f : pool.invokeAll(tasks)) {
            ids.add(f.get());
        }
        pool.shutdown();

        long confirmed = ids.stream().filter(id -> outcomes(id).contains("InventoryUpdated")).count();
        assertThat(confirmed).isEqualTo(1);
        assertThat(available(plenty)).as("only the winner keeps its unit").isEqualTo(2);
        assertThat(available(scarce)).isEqualTo(1);
    }

    private OrderCancelled cancelled(UUID orderId) {
        return new OrderCancelled(UUID.randomUUID(), orderId, UUID.randomUUID(), "TEST", Instant.now());
    }

    @Test
    void crashedInProgressEventIsRecoveredWithoutLeakingOrLosingStock() {
        UUID p = seed(10);
        UUID eventId = UUID.randomUUID(), orderId = UUID.randomUUID();
        // State a crash would leave behind: claimed IN_PROGRESS, 2 units reserved + ledgered, but no outcome written.
        jdbc.update("update stock set available = available - 2 where product_id = ?", p);
        jdbc.update("insert into processed_events(event_id, status) values (?, 'IN_PROGRESS')", eventId);
        jdbc.update("insert into reservation_ledger(id,event_id,order_id,product_id,quantity) values (?,?,?,?,2)",
                UUID.randomUUID(), eventId, orderId, p);
        assertThat(available(p)).isEqualTo(8);

        processor.process(order(eventId, orderId, item(p, 2))); // Kafka redelivers the event

        assertThat(available(p)).as("released the crashed attempt's 2, then reserved 2 again").isEqualTo(8);
        assertThat(outcomes(orderId)).as("the lost event is now produced").containsExactly("InventoryUpdated");
        assertThat(jdbc.queryForObject("select count(*) from reservation_ledger where event_id = ?", Long.class, eventId)).isEqualTo(1);
    }

    @Test
    void cancelReleasesReservedStockExactlyOnce() {
        UUID p = seed(10);
        UUID orderId = UUID.randomUUID();
        processor.process(order(UUID.randomUUID(), orderId, item(p, 4)));
        assertThat(available(p)).isEqualTo(6);

        OrderCancelled cancel = cancelled(orderId);
        processor.processCancelled(cancel);
        processor.processCancelled(cancel);              // duplicate delivery
        processor.processCancelled(cancelled(orderId));  // a second, different cancel event for the same order

        assertThat(available(p)).isEqualTo(10);
    }

    @Test
    void cancellingAnOutOfStockOrderReleasesNothing() {
        UUID enough = seed(10), scarce = seed(1);
        UUID orderId = UUID.randomUUID();
        processor.process(order(UUID.randomUUID(), orderId, item(enough, 3), item(scarce, 5)));
        processor.processCancelled(cancelled(orderId));
        assertThat(available(enough)).isEqualTo(10);
        assertThat(available(scarce)).isEqualTo(1);
    }

    @Test
    void cancelArrivingBeforeOrderPlacedPreventsAnyReservation() {
        UUID p = seed(10);
        UUID orderId = UUID.randomUUID();

        processor.processCancelled(cancelled(orderId));
        processor.process(order(UUID.randomUUID(), orderId, item(p, 3)));

        assertThat(available(p)).isEqualTo(10);
        assertThat(outcomes(orderId)).isEmpty();
    }
}
