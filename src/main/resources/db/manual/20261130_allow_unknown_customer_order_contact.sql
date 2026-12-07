-- Permite crear pedidos de clientes desconocidos sin datos de contacto.
-- Ejecutar conectado a la MISMA base de datos utilizada por la aplicación (DB_URL).
-- El script trabaja sobre el esquema visible en current_schema(), que debe coincidir
-- con el esquema donde Hibernate resuelve la tabla orders.

DO $migration$
DECLARE
    v_schema text := current_schema();
    v_orders regclass;
    v_address_nullable boolean;
    v_phone_nullable boolean;
BEGIN
    RAISE NOTICE 'Base de datos: %, esquema actual: %, usuario: %',
        current_database(), v_schema, current_user;

    IF v_schema IS NULL THEN
        RAISE EXCEPTION 'No se pudo determinar el esquema actual de PostgreSQL.';
    END IF;

    v_orders := to_regclass(format('%I.orders', v_schema));

    IF v_orders IS NULL THEN
        RAISE EXCEPTION
            'No existe %.orders en la conexión actual. Verifica DB_URL y search_path antes de ejecutar la migración.',
            v_schema;
    END IF;

    EXECUTE format(
        'ALTER TABLE %I.orders
            ALTER COLUMN phone DROP NOT NULL,
            ALTER COLUMN address DROP NOT NULL',
        v_schema
    );

    EXECUTE format(
        'ALTER TABLE %I.orders
            ADD COLUMN IF NOT EXISTS city varchar(150),
            ADD COLUMN IF NOT EXISTS commune varchar(150),
            ADD COLUMN IF NOT EXISTS customer_rut varchar(12),
            ADD COLUMN IF NOT EXISTS customer_business_name varchar(200),
            ADD COLUMN IF NOT EXISTS customer_giro varchar(150),
            ADD COLUMN IF NOT EXISTS customer_email varchar(150)',
        v_schema
    );

    SELECT NOT a.attnotnull
      INTO v_address_nullable
      FROM pg_attribute a
     WHERE a.attrelid = v_orders
       AND a.attname = 'address'
       AND NOT a.attisdropped;

    SELECT NOT a.attnotnull
      INTO v_phone_nullable
      FROM pg_attribute a
     WHERE a.attrelid = v_orders
       AND a.attname = 'phone'
       AND NOT a.attisdropped;

    IF v_address_nullable IS DISTINCT FROM true
       OR v_phone_nullable IS DISTINCT FROM true THEN
        RAISE EXCEPTION
            'Migración incompleta en %.orders: address nullable=%, phone nullable=%',
            v_schema, v_address_nullable, v_phone_nullable;
    END IF;

    RAISE NOTICE
        'Migración aplicada correctamente en %.orders: address y phone aceptan NULL.',
        v_schema;
END
$migration$;
