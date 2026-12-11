ALTER TABLE print_orders
    ALTER COLUMN grams DROP NOT NULL,
    ALTER COLUMN price DROP NOT NULL,
    ADD COLUMN model_url varchar(2048),
    ADD CONSTRAINT print_orders_mass_and_price_consistent CHECK (
        (grams IS NOT NULL AND price IS NOT NULL)
        OR (grams IS NULL AND price IS NULL AND status IN ('PENDING', 'CANCELLED'))
    );
