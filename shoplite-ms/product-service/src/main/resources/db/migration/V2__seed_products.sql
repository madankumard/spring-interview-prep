INSERT INTO products (id, name, price, cost_price, stock_quantity, created_at, created_by, updated_at, updated_by)
VALUES (1, 'Wireless Mouse',      24.99, 12.00, 50, now(), 'system', now(), 'system'),
       (2, 'Mechanical Keyboard', 89.00, 45.00, 20, now(), 'system', now(), 'system'),
       (3, 'USB-C Hub',           39.50, 18.00, 35, now(), 'system', now(), 'system'),
       (4, '27-inch Monitor',    249.00, 160.00, 8, now(), 'system', now(), 'system'),
       (5, 'Laptop Stand',        29.95, 11.00,  0, now(), 'system', now(), 'system');

-- next nextval() returns max(id) + 50, so Hibernate's first block of 50 starts right after max(id)
SELECT setval('products_seq', (SELECT coalesce(max(id), 0) FROM products) + 50, false);
