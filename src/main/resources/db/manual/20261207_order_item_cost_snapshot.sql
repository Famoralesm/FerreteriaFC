-- Conserva el costo neto por unidad base al momento de confirmar el pago.
-- Los pedidos históricos existentes quedan NULL hasta una eventual reconstrucción controlada.
ALTER TABLE order_items
    ADD COLUMN IF NOT EXISTS cost_price_snapshot NUMERIC(15,4);
