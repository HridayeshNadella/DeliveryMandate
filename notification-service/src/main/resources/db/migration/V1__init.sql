-- One row per inventory event we notified about. The UNIQUE(event_id) constraint is the
-- idempotency guard: Kafka delivers at least once, a redelivered event inserts nothing.
CREATE TABLE notifications (
    id           UUID PRIMARY KEY,
    event_id     UUID NOT NULL UNIQUE,
    order_id     UUID NOT NULL,
    customer_id  UUID NOT NULL,
    type         VARCHAR(40) NOT NULL,
    message      TEXT NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_notifications_customer ON notifications (customer_id, created_at DESC);
CREATE INDEX idx_notifications_order ON notifications (order_id);
