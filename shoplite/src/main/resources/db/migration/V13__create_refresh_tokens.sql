CREATE TABLE refresh_tokens (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    token_hash VARCHAR(64)              NOT NULL CONSTRAINT uq_refresh_tokens_hash UNIQUE,
    username   VARCHAR(50)              NOT NULL CONSTRAINT fk_refresh_tokens_user
                                            REFERENCES app_users (username) ON DELETE CASCADE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_refresh_tokens_username ON refresh_tokens (username);