-- Transactional Outbox (M10, MS 7): a request to another service, written in the SAME transaction as the
-- business change that needs it. The relay sends due rows and sets sent_at; a failed send waits for
-- next_attempt_at (exponential backoff), so nothing is lost while product-service is down.

CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    event_type      VARCHAR(50)              NOT NULL
        CONSTRAINT chk_outbox_events_type CHECK (event_type IN ('STOCK_RELEASE_REQUESTED')),
    order_id        BIGINT                   NOT NULL CONSTRAINT fk_outbox_events_order REFERENCES orders (id),
    reservation_id  UUID                     NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts        INTEGER                  NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_error      VARCHAR(500),
    sent_at         TIMESTAMP WITH TIME ZONE
);

-- partial index: the relay only ever looks for unsent rows, so sent ones don't slow it down
CREATE INDEX idx_outbox_events_due ON outbox_events (next_attempt_at) WHERE sent_at IS NULL;