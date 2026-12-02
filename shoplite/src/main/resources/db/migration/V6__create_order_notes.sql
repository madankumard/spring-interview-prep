CREATE SEQUENCE order_notes_seq INCREMENT BY 50;

CREATE TABLE order_notes (
    id         BIGINT PRIMARY KEY,
    order_id   BIGINT                   NOT NULL CONSTRAINT fk_order_notes_order REFERENCES orders (id),
    text       VARCHAR(1000)            NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_order_notes_order_id ON order_notes (order_id);