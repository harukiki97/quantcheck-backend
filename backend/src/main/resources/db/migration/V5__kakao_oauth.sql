ALTER TABLE users
  ADD COLUMN IF NOT EXISTS kakao_id varchar(64);

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_kakao_id
  ON users(kakao_id)
  WHERE kakao_id IS NOT NULL;
