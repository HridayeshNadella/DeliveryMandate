ALTER TABLE orders
    ADD COLUMN order_type   VARCHAR(12)   NOT NULL DEFAULT 'TAKEAWAY',
    ADD COLUMN platform_fee NUMERIC(12, 2) NOT NULL DEFAULT 0,
    -- orders placed before wallets existed were never paid for: they are never refunded and never paid out
    ADD COLUMN paid         BOOLEAN       NOT NULL DEFAULT FALSE,
    ADD COLUMN pickup_code  VARCHAR(6),
    ADD COLUMN released_at  TIMESTAMPTZ,
    ADD COLUMN served_at    TIMESTAMPTZ;

-- One row per customer id, plus the accounts SHOP (owner takings) and PLATFORM (admin fees).
CREATE TABLE wallet_balance (
    account  VARCHAR(64)    PRIMARY KEY,
    balance  NUMERIC(14, 2) NOT NULL CHECK (balance >= 0)
);
