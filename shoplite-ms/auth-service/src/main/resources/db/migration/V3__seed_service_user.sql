-- A machine account for order-service (M10, MS 7): the outbox relay runs on a scheduler thread, with no
-- customer token to relay, so it logs in as itself. Password: order-service-pass (dev only).
-- SERVICE grants stock:release, which product-service requires for releasing a stock reservation.
INSERT INTO app_users (username, password_hash) VALUES
    ('order-service', '{bcrypt}$2a$12$7lgw4qBdKlC6HyTqDsz9DO6oSmLCUTkNpCBYVFv/kCqxH2/8QyjYS');

INSERT INTO app_user_roles (user_id, role)
SELECT id, 'SERVICE' FROM app_users WHERE username = 'order-service';