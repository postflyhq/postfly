-- What an API key may do: read, write or both. A key that was created before keys had scopes
-- can do everything, as it could before. A new key is created with the scopes that it is given.
ALTER TABLE api_keys ADD COLUMN scopes text[] NOT NULL DEFAULT ARRAY['read', 'write'];

-- Who did what through the API, and what came of it. An entry is written in the transaction of
-- the change where there is one. It is never changed, and old entries are deleted by retention.
-- The details have ids, counts and the names of fields: never a body, a secret or a prompt.
CREATE TABLE audit_log (
  id uuid PRIMARY KEY DEFAULT uuidv7(),
  at timestamptz NOT NULL DEFAULT now(),
  -- user, api_key or system
  actor_type text NOT NULL,
  actor_id uuid,
  -- The email address of a user, or the prefix of a key
  actor_label text,
  -- Such as delivery.retry or connection.update
  action text NOT NULL,
  target_type text,
  target_id uuid,
  -- ok, denied or error
  result text NOT NULL,
  details jsonb NOT NULL DEFAULT '{}'::jsonb
);

CREATE INDEX audit_log_time ON audit_log (at DESC);
CREATE INDEX audit_log_target ON audit_log (target_type, target_id, at DESC);

-- The entries about a delivery name its event in the details, so that the page of an event finds
-- them together with those about the event itself.
CREATE INDEX audit_log_event ON audit_log ((details ->> 'eventId'), at DESC)
  WHERE details ->> 'eventId' IS NOT NULL;
