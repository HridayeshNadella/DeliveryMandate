-- Every stock reservation is recorded here IN THE SAME TRANSACTION as the stock decrement, so after a crash we always
-- know exactly what an unfinished event had reserved and can give it back before reprocessing.
ALTER TABLE processed_events ADD COLUMN status VARCHAR(12) NOT NULL DEFAULT 'DONE';  -- IN_PROGRESS | DONE

CREATE TABLE reservation_ledger (
    id          UUID PRIMARY KEY,
    event_id    UUID NOT NULL,
    order_id    UUID NOT NULL,
    product_id  UUID NOT NULL,
    quantity    INTEGER NOT NULL CHECK (quantity > 0)
);
CREATE INDEX idx_ledger_event ON reservation_ledger (event_id);
CREATE INDEX idx_ledger_order ON reservation_ledger (order_id);

-- If OrderCancelled is ever processed before its OrderPlaced, the later OrderPlaced must not reserve anything.
CREATE TABLE cancelled_orders (
    order_id      UUID PRIMARY KEY,
    cancelled_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
