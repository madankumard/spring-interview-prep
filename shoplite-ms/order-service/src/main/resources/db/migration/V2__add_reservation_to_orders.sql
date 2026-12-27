-- Saga state (M10): which stock reservation in product-service belongs to this order.
-- The compensation (and later the outbox relay) releases exactly this reservation.
-- Nullable: orders placed before M10 have none.

ALTER TABLE orders ADD COLUMN reservation_id UUID;

CREATE UNIQUE INDEX uq_orders_reservation_id ON orders (reservation_id);