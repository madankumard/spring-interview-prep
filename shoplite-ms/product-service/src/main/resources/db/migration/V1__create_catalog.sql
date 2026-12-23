-- product-service owns the catalog: products (with stock) and their reviews.
-- Final shape of monolith migrations V1-V4, V9, V11 in one script: a new service starts a clean history.

CREATE SEQUENCE products_seq INCREMENT BY 50;

CREATE TABLE products (
    id             BIGINT PRIMARY KEY,
    name           VARCHAR(100)             NOT NULL,
    price          NUMERIC(10, 2)           NOT NULL,
    cost_price     NUMERIC(10, 2),
    stock_quantity INTEGER                  NOT NULL DEFAULT 0,
    version        BIGINT                   NOT NULL DEFAULT 0,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by     VARCHAR(100)             NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by     VARCHAR(100)             NOT NULL
);

CREATE TABLE product_reviews (
    id         UUID PRIMARY KEY,
    product_id BIGINT  NOT NULL CONSTRAINT fk_product_reviews_product REFERENCES products (id),
    rating     INTEGER NOT NULL CONSTRAINT chk_product_reviews_rating CHECK (rating BETWEEN 1 AND 5),
    comment    VARCHAR(500),
    version    BIGINT  NOT NULL
);

CREATE INDEX idx_product_reviews_product_id ON product_reviews (product_id);
