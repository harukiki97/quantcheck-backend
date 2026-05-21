ALTER TABLE users
  ADD COLUMN IF NOT EXISTS auth_provider varchar(20) NOT NULL DEFAULT 'EMAIL',
  ADD COLUMN IF NOT EXISTS google_sub varchar(255),
  ADD COLUMN IF NOT EXISTS avatar_url text;

ALTER TABLE users
  ALTER COLUMN password_hash DROP NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_google_sub
  ON users(google_sub)
  WHERE google_sub IS NOT NULL;
