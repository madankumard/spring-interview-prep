CREATE INDEX idx_orders_customer_placed_id
    ON orders (customer_email, placed_at DESC, id DESC);