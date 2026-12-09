CREATE TABLE app_users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL CONSTRAINT uq_app_users_username UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    locked        BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE TABLE app_user_roles (
    user_id BIGINT      NOT NULL CONSTRAINT fk_app_user_roles_user REFERENCES app_users (id) ON DELETE CASCADE,
    role    VARCHAR(30) NOT NULL,
    PRIMARY KEY (user_id, role)
);

INSERT INTO app_users (username, password_hash) VALUES
    ('ops',   '{bcrypt}$2a$10$0A/YEUTiOpCdV9kv5gs.qeMmDH26uyX183Mwi5w1ObwWgGNu3XtSC'),
    ('clerk', '{bcrypt}$2a$10$..h4F4fvqQJjEbGnX2141OzQnmPiI3CMD5a0bTHwA1GGJfsN9o9Ki'),
    ('admin', '{bcrypt}$2a$10$jzDmOGfuWnlLvA7xKxxgBuGHGoFzMNlvv3Jeeq2oOBj.TyTNJ78Le');

INSERT INTO app_user_roles (user_id, role)
SELECT id, 'ACTUATOR' FROM app_users WHERE username = 'ops'
UNION ALL
SELECT id, 'USER' FROM app_users WHERE username = 'clerk'
UNION ALL
SELECT id, 'USER' FROM app_users WHERE username = 'admin'
UNION ALL
SELECT id, 'ADMIN' FROM app_users WHERE username = 'admin';