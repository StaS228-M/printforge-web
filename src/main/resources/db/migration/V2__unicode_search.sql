ALTER TABLE accounts
    ALTER COLUMN display_name TYPE varchar(100) COLLATE pg_unicode_fast;
ALTER TABLE materials
    ALTER COLUMN name TYPE varchar(80) COLLATE pg_unicode_fast;
ALTER TABLE printers
    ALTER COLUMN name TYPE varchar(80) COLLATE pg_unicode_fast;
ALTER TABLE print_orders
    ALTER COLUMN title TYPE varchar(100) COLLATE pg_unicode_fast;

CREATE UNIQUE INDEX printers_folded_name_unique ON printers (lower(name));
