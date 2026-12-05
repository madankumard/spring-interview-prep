ALTER TABLE products
    ADD COLUMN created_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN created_by VARCHAR(100),
    ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN updated_by VARCHAR(100);

UPDATE products
SET created_at = now(),
    created_by = 'system',
    updated_at = now(),
    updated_by = 'system';

ALTER TABLE products
    ALTER COLUMN created_at SET NOT NULL,
    ALTER COLUMN created_by SET NOT NULL,
    ALTER COLUMN updated_at SET NOT NULL,
    ALTER COLUMN updated_by SET NOT NULL;
