-- The front door for agents: what lets a destination be slow, rate-limited and expensive.
--
-- How many deliveries a destination may get in a minute, or null for no limit. Each instance
-- counts what it sends by itself, so with several instances a destination can get that many
-- from each of them.
ALTER TABLE destinations ADD COLUMN rate_limit_per_minute int;

-- Whether the destination acknowledges a delivery later, with a request of its own to
-- /ack/{deliveryId}, after it took it with 202 Accepted. And how long Postfly waits for that,
-- in seconds, before it counts the attempt as one that failed.
ALTER TABLE destinations
  ADD COLUMN async_ack boolean NOT NULL DEFAULT false,
  ADD COLUMN ack_timeout_seconds int NOT NULL DEFAULT 1800;

-- A delivery has one more state, AWAITING_ACK: the destination took it with 202, and Postfly
-- waits for the acknowledgement until ack_deadline. ack_token_hash is the SHA-256 of the token
-- that the latest attempt carried, which the acknowledgement brings back. The token itself is
-- never stored.
ALTER TABLE deliveries
  ADD COLUMN ack_deadline timestamptz,
  ADD COLUMN ack_token_hash bytea;
-- The deliveries whose acknowledgement is overdue are looked for by their deadline, and the
-- stats count those that wait for one.
CREATE INDEX deliveries_awaiting_ack ON deliveries (ack_deadline) WHERE state = 'AWAITING_ACK';

-- What the acknowledgement of an attempt said: succeeded or failed, or expired when none came in
-- time. acked_at is when Postfly took it, and ack_message what the destination wrote, if it
-- wrote something.
ALTER TABLE delivery_attempts
  ADD COLUMN acked_at timestamptz,
  ADD COLUMN ack_status text,
  ADD COLUMN ack_message text;
