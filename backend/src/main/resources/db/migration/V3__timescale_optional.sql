DO $$
BEGIN
  EXECUTE 'CREATE EXTENSION IF NOT EXISTS timescaledb';
EXCEPTION WHEN OTHERS THEN
  RAISE NOTICE 'TimescaleDB extension is not available in this PostgreSQL instance. Continuing with a normal table.';
END $$;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_extension WHERE extname = 'timescaledb') THEN
    EXECUTE 'SELECT create_hypertable(''price_candles'', ''date'', if_not_exists => TRUE, migrate_data => TRUE)';
  END IF;
EXCEPTION WHEN OTHERS THEN
  RAISE NOTICE 'Could not convert price_candles to hypertable. Continuing with indexed PostgreSQL table.';
END $$;
