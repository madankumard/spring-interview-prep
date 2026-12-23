-- auth-service owns identity: users, their roles, refresh tokens and login lockout.
-- Final shape of monolith migrations V12-V14 in one script: a new service starts a clean history.

CREATE TABLE app_users (
    id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username              VARCHAR(50)  NOT NULL CONSTRAINT uq_app_users_username UNIQUE,
    password_hash         VARCHAR(100) NOT NULL,
    enabled               BOOLEAN      NOT NULL DEFAULT TRUE,
    locked                BOOLEAN      NOT NULL DEFAULT FALSE,
    failed_login_attempts INT          NOT NULL DEFAULT 0,
    locked_until          TIMESTAMP WITH TIME ZONE
);

CREATE TABLE app_user_roles (
    user_id BIGINT      NOT NULL CONSTRAINT fk_app_user_roles_user REFERENCES app_users (id) ON DELETE CASCADE,
    role    VARCHAR(30) NOT NULL,
    PRIMARY KEY (user_id, role)
);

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
