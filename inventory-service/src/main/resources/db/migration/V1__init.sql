CREATE TABLE stock (
    product_id  UUID PRIMARY KEY,
    available   INTEGER NOT NULL CHECK (available >= 0),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Idempotency: Kafka is at-least-once, so every consumed eventId is recorded in
-- the same transaction as the stock changes it caused.
CREATE TABLE processed_events (
    event_id      UUID PRIMARY KEY,
    processed_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
