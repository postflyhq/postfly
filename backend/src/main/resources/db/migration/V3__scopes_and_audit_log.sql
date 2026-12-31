-- What an API key may do: read, write or both. A key that was created before keys had scopes
-- can do everything, as it could before. A new key is created with the scopes that it is given.
ALTER TABLE api_keys ADD COLUMN scopes text[] NOT NULL DEFAULT ARRAY['read', 'write'];
