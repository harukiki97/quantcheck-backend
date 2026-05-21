CREATE TABLE IF NOT EXISTS password_reset_codes (
  id varchar(30) PRIMARY KEY,
  user_id varchar(20) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  code_hash varchar(255) NOT NULL,
  attempts integer NOT NULL DEFAULT 0,
  expires_at timestamptz NOT NULL,
  used_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_password_reset_codes_user_created
  ON password_reset_codes(user_id, created_at DESC);
