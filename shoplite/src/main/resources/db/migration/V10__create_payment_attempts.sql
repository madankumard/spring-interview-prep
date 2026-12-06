CREATE TABLE payment_attempts (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reference    VARCHAR(50)              NOT NULL,
    amount       NUMERIC(12, 2)           NOT NULL,
    outcome      VARCHAR(10)              NOT NULL,
    detail       VARCHAR(500),
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_payment_attempts_reference ON payment_attempts (reference);