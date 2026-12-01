ALTER TABLE products ALTER COLUMN id DROP IDENTITY;

CREATE SEQUENCE products_seq INCREMENT BY 50;

-- next nextval() returns max(id) + 50, so Hibernate's first block of 50 starts right after max(id)
SELECT setval('products_seq', (SELECT coalesce(max(id), 0) FROM products) + 50, false);