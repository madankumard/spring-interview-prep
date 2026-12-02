ALTER TABLE orders
    ADD COLUMN status               VARCHAR(20) NOT NULL DEFAULT 'PLACED'
        CONSTRAINT chk_orders_status CHECK (status IN ('PLACED', 'PAID', 'SHIPPED', 'CANCELLED')),
    ADD COLUMN payment_method       VARCHAR(3)  NOT NULL DEFAULT 'CC'
        CONSTRAINT chk_orders_payment_method CHECK (payment_method IN ('CC', 'PP', 'COD')),
    ADD COLUMN shipping_street      VARCHAR(200),
    ADD COLUMN shipping_city        VARCHAR(100),
    ADD COLUMN shipping_postal_code VARCHAR(20),
    ADD COLUMN shipping_country     VARCHAR(2);

ALTER TABLE orders
    ALTER COLUMN status DROP DEFAULT,
    ALTER COLUMN payment_method DROP DEFAULT;