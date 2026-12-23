-- order-service owns ordering: orders, their items and notes, and payment attempts.
-- Final shape of monolith migrations V5-V8, V10 in one script: a new service starts a clean history.
-- order_items.product_id has NO foreign key: products live in product-service's database.

CREATE SEQUENCE orders_seq INCREMENT BY 50;
CREATE SEQUENCE order_items_seq INCREMENT BY 50;
CREATE SEQUENCE order_notes_seq INCREMENT BY 50;

CREATE TABLE orders (
    id                   BIGINT PRIMARY KEY,
    customer_email       VARCHAR(254)             NOT NULL,
    placed_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    status               VARCHAR(20)              NOT NULL
        CONSTRAINT chk_orders_status CHECK (status IN ('PLACED', 'PAID', 'SHIPPED', 'CANCELLED')),
    payment_method       VARCHAR(3)               NOT NULL
        CONSTRAINT chk_orders_payment_method CHECK (payment_method IN ('CC', 'PP', 'COD')),
    shipping_street      VARCHAR(200),
    shipping_city        VARCHAR(100),
    shipping_postal_code VARCHAR(20),
    shipping_country     VARCHAR(2)
);

CREATE INDEX idx_orders_customer_placed_id ON orders (customer_email, placed_at DESC, id DESC);

CREATE TABLE order_items (
    id           BIGINT PRIMARY KEY,
    order_id     BIGINT         NOT NULL CONSTRAINT fk_order_items_order REFERENCES orders (id),
    product_id   BIGINT         NOT NULL,
    product_name VARCHAR(100)   NOT NULL,
    quantity     INTEGER        NOT NULL CONSTRAINT chk_order_items_quantity CHECK (quantity > 0),
    unit_price   NUMERIC(10, 2) NOT NULL
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);
CREATE INDEX idx_order_items_product_id ON order_items (product_id);

CREATE TABLE order_notes (
    id         BIGINT PRIMARY KEY,
    order_id   BIGINT                   NOT NULL CONSTRAINT fk_order_notes_order REFERENCES orders (id),
    text       VARCHAR(1000)            NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_order_notes_order_id ON order_notes (order_id);

CREATE TABLE payment_attempts (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reference    VARCHAR(50)              NOT NULL,
    amount       NUMERIC(12, 2)           NOT NULL,
    outcome      VARCHAR(10)              NOT NULL,
    detail       VARCHAR(500),
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_payment_attempts_reference ON payment_attempts (reference);
