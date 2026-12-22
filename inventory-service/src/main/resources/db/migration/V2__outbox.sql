-- Same outbox pattern as order-service: the result event is written in the same
-- transaction as the stock-release (if any); a poller publishes it to Kafka.
CREATE TABLE outbox_event (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(50) NOT NULL,
    aggregate_id    UUID NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    payload         TEXT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at         TIMESTAMPTZ,
    attempts        INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_outbox_unsent ON outbox_event (created_at) WHERE sent_at IS NULL;
