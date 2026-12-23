-- Runs once, only when the shoplite-ms-pgdata volume is empty.
-- One database + one user per service: no service can touch another service's tables.

CREATE USER auth_user WITH PASSWORD 'auth_pass';
CREATE DATABASE auth_db OWNER auth_user;

CREATE USER product_user WITH PASSWORD 'product_pass';
CREATE DATABASE product_db OWNER product_user;

CREATE USER order_user WITH PASSWORD 'order_pass';
CREATE DATABASE order_db OWNER order_user;

-- Only the owner may connect to each database.
REVOKE CONNECT ON DATABASE auth_db FROM PUBLIC;
REVOKE CONNECT ON DATABASE product_db FROM PUBLIC;
REVOKE CONNECT ON DATABASE order_db FROM PUBLIC;
