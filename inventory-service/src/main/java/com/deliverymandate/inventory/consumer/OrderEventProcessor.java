package com.deliverymandate.inventory.consumer;

import com.deliverymandate.events.InventoryUpdated;
import com.deliverymandate.events.OrderCancelled;
import com.deliverymandate.events.OrderPlaced;
import com.deliverymandate.events.OutOfStock;
import com.deliverymandate.inventory.domain.ReservationStore;
import com.deliverymandate.inventory.domain.StockRepository;
import com.deliverymandate.inventory.outbox.OutboxEvent;
import com.deliverymandate.inventory.outbox.OutboxRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Handles order events: idempotency claim, parallel per-line reservation, compensation, and the result via the outbox.
 * <p>
 * Reservations run on different threads, hence in different transactions. Each one records itself in the reservation
 * ledger atomically with the stock decrement. That ledger is what makes crashes safe: an event claimed IN_PROGRESS but
 * never finished is recovered on redelivery by releasing exactly what its ledger rows say was reserved, then
 * reprocessing from scratch. The decision (release-on-failure + outbox row + DONE) is a single transaction.
 */
@Component
public class OrderEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(OrderEventProcessor.class);

    private record LineOutcome(OrderPlaced.Item item, boolean reserved, int remaining) {
    }

    private final StockRepository stockRepository;
    private final ReservationStore store;
    private final TransactionTemplate tx;
    private final ThreadPoolTaskExecutor executor;
    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public OrderEventProcessor(StockRepository stockRepository, ReservationStore store, TransactionTemplate tx,
                               @Qualifier("stockCheckExecutor") ThreadPoolTaskExecutor executor,
                               OutboxRepository outboxRepository, ObjectMapper objectMapper) {
        this.stockRepository = stockRepository;
        this.store = store;
        this.tx = tx;
        this.executor = executor;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    public void process(OrderPlaced event) {
        Boolean proceed = tx.execute(s -> {
            if (!store.claim(event.eventId())) {
                if (store.isDone(event.eventId())) {
                    log.info("Duplicate OrderPlaced {} ignored", event.eventId());
                    return false;
                }
                log.warn("OrderPlaced {} was left IN_PROGRESS by a crashed attempt; recovering", event.eventId());
            }
            // Fresh claim: nothing to release. Recovery (or stragglers from an aborted attempt): give back what it held.
            store.releaseByEvent(event.eventId());
            if (store.isCancelled(event.orderId())) {
                log.info("Order {} was cancelled before its OrderPlaced was processed; not reserving", event.orderId());
                store.markDone(event.eventId());
                return false;
            }
            return true;
        });
        if (!Boolean.TRUE.equals(proceed)) {
            return;
        }

        List<LineOutcome> outcomes;
        try {
            List<CompletableFuture<LineOutcome>> futures = event.items().stream()
                    .map(item -> CompletableFuture.supplyAsync(() -> reserve(event, item), executor))
                    .toList();
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(30, TimeUnit.SECONDS);
            outcomes = futures.stream().map(CompletableFuture::join).toList();
        } catch (Exception e) {
            abort(event, e);
            throw e instanceof RuntimeException re ? re : new IllegalStateException(e);
        }

        List<UUID> failed = outcomes.stream().filter(o -> !o.reserved()).map(o -> o.item().productId()).toList();
        try {
            tx.executeWithoutResult(s -> {
                if (failed.isEmpty()) {
                    var results = outcomes.stream()
                            .map(o -> new InventoryUpdated.LineResult(o.item().productId(), o.item().quantity(), o.remaining()))
                            .toList();
                    enqueue(event.orderId(), "InventoryUpdated",
                            new InventoryUpdated(UUID.randomUUID(), event.orderId(), event.customerId(), results, Instant.now()));
                } else {
                    store.releaseByEvent(event.eventId());
                    enqueue(event.orderId(), "OutOfStock",
                            new OutOfStock(UUID.randomUUID(), event.orderId(), event.customerId(), failed, Instant.now()));
                }
                store.markDone(event.eventId());
            });
        } catch (RuntimeException e) {
            abort(event, e);
            throw e;
        }
    }

    /** Releases whatever was reserved for the order. Safe to run any number of times and in any order vs OrderPlaced. */
    public void processCancelled(OrderCancelled event) {
        tx.executeWithoutResult(s -> {
            if (!store.claim(event.eventId()) && store.isDone(event.eventId())) {
                log.info("Duplicate OrderCancelled {} ignored", event.eventId());
                return;
            }
            store.markCancelled(event.orderId());
            int released = store.releaseByOrder(event.orderId());
            store.markDone(event.eventId());
            log.info("Order {} cancelled ({}): released reservations for {} product line(s)", event.orderId(), event.reason(), released);
        });
    }

    private void abort(OrderPlaced event, Exception cause) {
        log.warn("Aborting OrderPlaced {}: {}", event.eventId(), cause.toString());
        tx.executeWithoutResult(s -> {
            store.releaseByEvent(event.eventId());
            store.unclaim(event.eventId());
        });
    }

    private LineOutcome reserve(OrderPlaced event, OrderPlaced.Item item) {
        return tx.execute(s -> {
            boolean ok = stockRepository.tryReserve(item.productId(), item.quantity()) == 1;
            if (ok) {
                store.record(event.eventId(), event.orderId(), item.productId(), item.quantity());
            }
            Integer remaining = stockRepository.findAvailable(item.productId());
            return new LineOutcome(item, ok, remaining == null ? 0 : remaining);
        });
    }

    private void enqueue(UUID orderId, String eventType, Object payload) {
        try {
            outboxRepository.save(new OutboxEvent("Inventory", orderId, eventType, objectMapper.writeValueAsString(payload)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + eventType, e);
        }
    }
}
