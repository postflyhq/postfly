-- The dry runs of bulk_retry, a tool of the MCP server. A dry run stores the failed deliveries
-- that it found, and a call with its token retries exactly those: with the API key that made the
-- dry run, with the same arguments, once, and before it expires. The token is kept as its
-- SHA-256 only.
CREATE TABLE mcp_confirmations (
  id             uuid PRIMARY KEY DEFAULT uuidv7(),
  token_hash     text NOT NULL UNIQUE,
  api_key_id     uuid NOT NULL REFERENCES api_keys(id) ON DELETE CASCADE,
  destination_id uuid NOT NULL REFERENCES destinations(id) ON DELETE CASCADE,
  -- The limits of the dry run, by when a delivery failed: from this moment on, and before the
  -- other. Without one, it does not limit.
  failed_from    timestamptz,
  failed_to      timestamptz,
  delivery_ids   uuid[] NOT NULL,
  created_at     timestamptz NOT NULL DEFAULT now(),
  expires_at     timestamptz NOT NULL
);
-- The dry runs that expired are deleted by the time they expired at.
CREATE INDEX mcp_confirmations_expiry ON mcp_confirmations (expires_at);
