CREATE TABLE shops (
    id         UUID PRIMARY KEY,
    owner_id   UUID         NOT NULL UNIQUE,          -- one shop per owner account
    name       VARCHAR(80)  NOT NULL,
    slug       VARCHAR(80)  NOT NULL UNIQUE,          -- the shop's link: /s/<slug>
    status     VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Products from before shops existed keep a NULL shop: no menu shows them and nobody can order them.
ALTER TABLE products ADD COLUMN shop_id UUID REFERENCES shops (id);
CREATE INDEX idx_products_shop ON products (shop_id) WHERE active;
