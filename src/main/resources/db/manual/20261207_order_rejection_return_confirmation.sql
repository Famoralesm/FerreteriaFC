-- Confirmaciones obligatorias para rechazos de pedidos.
-- Ejecutar en la misma base de datos y esquema utilizados por la aplicación.

ALTER TABLE orders
    ADD COLUMN IF NOT EXISTS rejection_reason TEXT,
    ADD COLUMN IF NOT EXISTS rejection_products_returned BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS rejection_money_returned BOOLEAN NOT NULL DEFAULT FALSE;
