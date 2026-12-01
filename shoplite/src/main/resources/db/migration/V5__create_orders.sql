CREATE SEQUENCE orders_seq INCREMENT BY 50;
CREATE SEQUENCE order_items_seq INCREMENT BY 50;

CREATE TABLE orders (
    id             BIGINT PRIMARY KEY,
    customer_email VARCHAR(254)             NOT NULL,
    placed_at      TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE order_items (
    id         BIGINT PRIMARY KEY,
    order_id   BIGINT         NOT NULL CONSTRAINT fk_order_items_order REFERENCES orders (id),
    product_id BIGINT         NOT NULL CONSTRAINT fk_order_items_product REFERENCES products (id),
    quantity   INTEGER        NOT NULL CONSTRAINT chk_order_items_quantity CHECK (quantity > 0),
    unit_price NUMERIC(10, 2) NOT NULL
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);
CREATE INDEX idx_order_items_product_id ON order_items (product_id);