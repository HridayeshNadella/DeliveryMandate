-- Which shop an order belongs to, who owns it, and where the customer sits.
-- Orders from before shops existed keep NULLs: no owner sees them and none is paid out to a shop.
ALTER TABLE orders
    ADD COLUMN shop_id  UUID,
    ADD COLUMN owner_id UUID,
    ADD COLUMN seat     VARCHAR(20);
CREATE INDEX idx_orders_owner ON orders (owner_id, status);
