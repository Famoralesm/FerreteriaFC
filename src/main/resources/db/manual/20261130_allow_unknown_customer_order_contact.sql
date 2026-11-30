-- Habilita pedidos de clientes desconocidos sin datos de contacto.
-- Ejecutar una sola vez en la base ferreteria antes de probar el alta de pedidos.
-- Las operaciones son idempotentes para permitir repetir el script con seguridad.

ALTER TABLE IF EXISTS orders
    ALTER COLUMN phone DROP NOT NULL;

ALTER TABLE IF EXISTS orders
    ALTER COLUMN address DROP NOT NULL;

ALTER TABLE IF EXISTS orders
    ADD COLUMN IF NOT EXISTS city varchar(150);

ALTER TABLE IF EXISTS orders
    ADD COLUMN IF NOT EXISTS commune varchar(150);

ALTER TABLE IF EXISTS orders
    ADD COLUMN IF NOT EXISTS customer_rut varchar(12);

ALTER TABLE IF EXISTS orders
    ADD COLUMN IF NOT EXISTS customer_business_name varchar(200);

ALTER TABLE IF EXISTS orders
    ADD COLUMN IF NOT EXISTS customer_giro varchar(150);

ALTER TABLE IF EXISTS orders
    ADD COLUMN IF NOT EXISTS customer_email varchar(150);
