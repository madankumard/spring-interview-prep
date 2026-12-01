CREATE TABLE product_reviews (
    id         UUID PRIMARY KEY,
    product_id BIGINT  NOT NULL CONSTRAINT fk_product_reviews_product REFERENCES products (id),
    rating     INTEGER NOT NULL CONSTRAINT chk_product_reviews_rating CHECK (rating BETWEEN 1 AND 5),
    comment    VARCHAR(500),
    version    BIGINT  NOT NULL
);

CREATE INDEX idx_product_reviews_product_id ON product_reviews (product_id);