-- How much the owner last stocked, so "low stock" can mean "20% or less of that".
ALTER TABLE stock ADD COLUMN capacity INTEGER NOT NULL DEFAULT 0;
UPDATE stock SET capacity = available;
