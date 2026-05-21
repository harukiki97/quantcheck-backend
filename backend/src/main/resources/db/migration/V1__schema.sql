CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE IF NOT EXISTS users (
  id varchar(20) PRIMARY KEY,
  email varchar(255) NOT NULL UNIQUE,
  password_hash varchar(255) NOT NULL,
  nickname varchar(50) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS refresh_tokens (
  id varchar(30) PRIMARY KEY,
  user_id varchar(20) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash varchar(255) NOT NULL,
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS symbols (
  ticker varchar(10) PRIMARY KEY,
  name varchar(255) NOT NULL,
  exchange varchar(20) NOT NULL,
  sector varchar(50),
  currency char(3) NOT NULL DEFAULT 'USD',
  data_start date NOT NULL,
  data_end date NOT NULL,
  is_active boolean NOT NULL DEFAULT true,
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS price_candles (
  ticker varchar(10) NOT NULL REFERENCES symbols(ticker) ON DELETE RESTRICT,
  date date NOT NULL,
  open numeric(20, 8) NOT NULL,
  high numeric(20, 8) NOT NULL,
  low numeric(20, 8) NOT NULL,
  close numeric(20, 8) NOT NULL,
  adjusted_close numeric(20, 8) NOT NULL,
  volume bigint NOT NULL,
  PRIMARY KEY (ticker, date)
);

CREATE TABLE IF NOT EXISTS strategies (
  id varchar(20) PRIMARY KEY,
  user_id varchar(20) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  symbol_ticker varchar(10) NOT NULL REFERENCES symbols(ticker) ON DELETE RESTRICT,
  name varchar(100) NOT NULL,
  type varchar(30) NOT NULL,
  params jsonb NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS backtest_jobs (
  id varchar(20) PRIMARY KEY,
  user_id varchar(20) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  strategy_id varchar(20) REFERENCES strategies(id) ON DELETE SET NULL,
  strategy_snapshot jsonb NOT NULL,
  symbol_snapshot varchar(10) NOT NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  initial_capital numeric(20, 8) NOT NULL,
  options jsonb NOT NULL DEFAULT '{}'::jsonb,
  status varchar(15) NOT NULL DEFAULT 'PENDING',
  error_code varchar(50),
  error_message text,
  created_at timestamptz NOT NULL DEFAULT now(),
  started_at timestamptz,
  completed_at timestamptz,
  CONSTRAINT chk_status CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED')),
  CONSTRAINT chk_period CHECK (period_end > period_start)
);

CREATE TABLE IF NOT EXISTS backtest_results (
  backtest_job_id varchar(20) PRIMARY KEY REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  total_return numeric(20, 8) NOT NULL,
  annualized_return numeric(20, 8) NOT NULL,
  mdd numeric(20, 8) NOT NULL,
  mdd_start_date date,
  mdd_end_date date,
  sharpe numeric(20, 8),
  volatility numeric(20, 8),
  win_rate numeric(10, 8),
  trade_count integer NOT NULL,
  final_capital numeric(20, 8) NOT NULL,
  no_cost_return numeric(20, 8) NOT NULL,
  fee_only_return numeric(20, 8) NOT NULL,
  with_slippage_return numeric(20, 8) NOT NULL,
  with_tax_return numeric(20, 8) NOT NULL,
  fee_rate numeric(10, 8) NOT NULL,
  slippage_rate numeric(10, 8) NOT NULL,
  tax_rate numeric(10, 8) NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS risk_metrics (
  backtest_job_id varchar(20) PRIMARY KEY REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  sortino numeric(20, 8),
  calmar numeric(20, 8),
  var_95_daily numeric(20, 8),
  var_99_daily numeric(20, 8),
  skewness numeric(20, 8),
  kurtosis numeric(20, 8),
  best_day_date date,
  best_day_return numeric(20, 8),
  worst_day_date date,
  worst_day_return numeric(20, 8),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS backtest_timeseries (
  backtest_job_id varchar(20) NOT NULL REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  date date NOT NULL,
  cumulative_return numeric(20, 8) NOT NULL,
  drawdown numeric(20, 8) NOT NULL,
  benchmark_return numeric(20, 8),
  PRIMARY KEY (backtest_job_id, date)
);

CREATE TABLE IF NOT EXISTS walkforward_windows (
  id bigserial PRIMARY KEY,
  backtest_job_id varchar(20) NOT NULL REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  window_id smallint NOT NULL,
  is_start date NOT NULL,
  is_end date NOT NULL,
  oos_start date NOT NULL,
  oos_end date NOT NULL,
  is_return numeric(20, 8) NOT NULL,
  oos_return numeric(20, 8) NOT NULL,
  is_sharpe numeric(20, 8),
  oos_sharpe numeric(20, 8),
  best_params jsonb NOT NULL,
  UNIQUE (backtest_job_id, window_id)
);

CREATE TABLE IF NOT EXISTS monte_carlo_summary (
  backtest_job_id varchar(20) PRIMARY KEY REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  iterations integer NOT NULL,
  method varchar(30) NOT NULL,
  final_p5 numeric(20, 8) NOT NULL,
  final_p25 numeric(20, 8) NOT NULL,
  final_p50 numeric(20, 8) NOT NULL,
  final_p75 numeric(20, 8) NOT NULL,
  final_p95 numeric(20, 8) NOT NULL,
  negative_outcome_prob numeric(10, 8) NOT NULL,
  interpretation_code varchar(50),
  histogram jsonb NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS monte_carlo_quantiles (
  backtest_job_id varchar(20) NOT NULL REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  date date NOT NULL,
  p5 numeric(20, 8) NOT NULL,
  p25 numeric(20, 8) NOT NULL,
  p50 numeric(20, 8) NOT NULL,
  p75 numeric(20, 8) NOT NULL,
  p95 numeric(20, 8) NOT NULL,
  PRIMARY KEY (backtest_job_id, date)
);

CREATE TABLE IF NOT EXISTS backtest_trades (
  id bigserial PRIMARY KEY,
  backtest_job_id varchar(20) NOT NULL REFERENCES backtest_jobs(id) ON DELETE CASCADE,
  trade_id integer NOT NULL,
  side varchar(4) NOT NULL,
  trade_date date NOT NULL,
  price numeric(20, 8) NOT NULL,
  shares numeric(20, 8) NOT NULL,
  amount numeric(20, 8) NOT NULL,
  fee numeric(20, 8) NOT NULL DEFAULT 0,
  slippage numeric(20, 8) NOT NULL DEFAULT 0,
  tax numeric(20, 8) NOT NULL DEFAULT 0,
  signal varchar(50),
  portfolio_value_after numeric(20, 8) NOT NULL,
  CONSTRAINT chk_side CHECK (side IN ('BUY', 'SELL')),
  UNIQUE (backtest_job_id, trade_id)
);

CREATE INDEX IF NOT EXISTS idx_users_email ON users(email);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user_id ON refresh_tokens(user_id);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_token_hash ON refresh_tokens(token_hash);
CREATE INDEX IF NOT EXISTS idx_symbols_name_trgm ON symbols USING gin(name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_symbols_active ON symbols(is_active) WHERE is_active = true;
CREATE INDEX IF NOT EXISTS idx_price_candles_ticker_date_desc ON price_candles(ticker, date DESC);
CREATE INDEX IF NOT EXISTS idx_strategies_user_id_created ON strategies(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_backtest_jobs_user_created ON backtest_jobs(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_backtest_jobs_status_created ON backtest_jobs(status, created_at) WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX IF NOT EXISTS idx_backtest_timeseries_job ON backtest_timeseries(backtest_job_id);
CREATE INDEX IF NOT EXISTS idx_wf_windows_job ON walkforward_windows(backtest_job_id, window_id);
CREATE INDEX IF NOT EXISTS idx_mc_quantiles_job ON monte_carlo_quantiles(backtest_job_id);
CREATE INDEX IF NOT EXISTS idx_trades_job_date ON backtest_trades(backtest_job_id, trade_date);
