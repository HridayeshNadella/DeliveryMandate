package com.deliverymandate.inventory.domain;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** Idempotency claims, the reservation ledger and cancellation tombstones. All methods join the caller's transaction. */
@Component
public class ReservationStore {

    private final JdbcTemplate jdbc;

    public ReservationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** True if this call claimed the event; false if it was claimed before (see {@link #isDone}). */
    public boolean claim(UUID eventId) {
        return jdbc.update("INSERT INTO processed_events (event_id, status) VALUES (?, 'IN_PROGRESS') ON CONFLICT DO NOTHING", eventId) == 1;
    }

    public boolean isDone(UUID eventId) {
        List<String> s = jdbc.queryForList("SELECT status FROM processed_events WHERE event_id = ?", String.class, eventId);
        return !s.isEmpty() && "DONE".equals(s.get(0));
    }

    public void markDone(UUID eventId) {
        jdbc.update("UPDATE processed_events SET status = 'DONE' WHERE event_id = ?", eventId);
    }

    public void unclaim(UUID eventId) {
        jdbc.update("DELETE FROM processed_events WHERE event_id = ?", eventId);
    }

    public void record(UUID eventId, UUID orderId, UUID productId, int quantity) {
        jdbc.update("INSERT INTO reservation_ledger (id, event_id, order_id, product_id, quantity) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), eventId, orderId, productId, quantity);
    }

    /** Atomically deletes the event's ledger rows and gives that stock back (one statement: no double release). */
    public int releaseByEvent(UUID eventId) {
        return release("event_id", eventId);
    }

    public int releaseByOrder(UUID orderId) {
        return release("order_id", orderId);
    }

    private int release(String column, UUID id) {
        return jdbc.update("WITH del AS (DELETE FROM reservation_ledger WHERE " + column + " = ? RETURNING product_id, quantity), "
                + "agg AS (SELECT product_id, SUM(quantity) AS q FROM del GROUP BY product_id) "
                + "UPDATE stock s SET available = s.available + agg.q, updated_at = now() FROM agg WHERE s.product_id = agg.product_id", id);
    }

    public void markCancelled(UUID orderId) {
        jdbc.update("INSERT INTO cancelled_orders (order_id) VALUES (?) ON CONFLICT DO NOTHING", orderId);
    }

    public boolean isCancelled(UUID orderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM cancelled_orders WHERE order_id = ?)", Boolean.class, orderId));
    }
}
