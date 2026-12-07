-- Agrega el porcentaje objetivo de ganancia para recalcular el precio de venta
-- por unidad base al recibir nuevas compras.
ALTER TABLE products
    ADD COLUMN IF NOT EXISTS target_profit_percentage NUMERIC(8,4);
