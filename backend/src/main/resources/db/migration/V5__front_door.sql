-- The front door for agents: what lets a destination be slow, rate-limited and expensive.
--
-- How many deliveries a destination may get in a minute, or null for no limit. Each instance
-- counts what it sends by itself, so with several instances a destination can get that many
-- from each of them.
ALTER TABLE destinations ADD COLUMN rate_limit_per_minute int;
