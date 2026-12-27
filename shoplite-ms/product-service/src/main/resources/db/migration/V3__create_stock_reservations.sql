-- Saga step 1 (M10): a reservation is now a record, not just a lower stock_quantity,
-- so the compensation can find it and put exactly that stock back.
-- The id comes from order-service, so the same UUID names the reservation in both services.

CREATE TABLE stock_reservations (
    id          UUID PRIMARY KEY,
    status      VARCHAR(10)              NOT NULL
        CONSTRAINT chk_stock_reservations_status CHECK (status IN ('RESERVED', 'RELEASED')),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    released_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE stock_reservation_lines (
    reservation_id UUID    NOT NULL CONSTRAINT fk_stock_reservation_lines_reservation REFERENCES stock_reservations (id),
    product_id     BIGINT  NOT NULL CONSTRAINT fk_stock_reservation_lines_product REFERENCES products (id),
    quantity       INTEGER NOT NULL CONSTRAINT chk_stock_reservation_lines_quantity CHECK (quantity > 0),
    PRIMARY KEY (reservation_id, product_id)
);
