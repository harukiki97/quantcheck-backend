INSERT INTO symbols(ticker, name, exchange, sector, currency, data_start, data_end) VALUES
  ('AAPL', 'Apple Inc.', 'NASDAQ', 'Technology', 'USD', '2010-01-04', '2026-05-08'),
  ('SPY', 'SPDR S&P 500 ETF Trust', 'NYSEARCA', 'ETF', 'USD', '2010-01-04', '2026-05-08'),
  ('QQQ', 'Invesco QQQ Trust', 'NASDAQ', 'ETF', 'USD', '2010-01-04', '2026-05-08'),
  ('MSFT', 'Microsoft Corporation', 'NASDAQ', 'Technology', 'USD', '2010-01-04', '2026-05-08'),
  ('NVDA', 'NVIDIA Corporation', 'NASDAQ', 'Technology', 'USD', '2010-01-04', '2026-05-08'),
  ('TSLA', 'Tesla Inc.', 'NASDAQ', 'Consumer Discretionary', 'USD', '2010-06-29', '2026-05-08'),
  ('META', 'Meta Platforms Inc.', 'NASDAQ', 'Communication Services', 'USD', '2012-05-18', '2026-05-08'),
  ('GOOGL', 'Alphabet Inc. Class A', 'NASDAQ', 'Communication Services', 'USD', '2010-01-04', '2026-05-08')
ON CONFLICT (ticker) DO UPDATE SET
  name = EXCLUDED.name,
  exchange = EXCLUDED.exchange,
  sector = EXCLUDED.sector,
  data_end = EXCLUDED.data_end,
  updated_at = now();
