-- The AI features: how many requests Postfly sent to their model on each day, in UTC. This is
-- what POSTFLY_AI_DAILY_REQUEST_LIMIT is held against, for all instances together. A request is
-- counted before it is sent, so the count has the requests that failed too.
CREATE TABLE ai_usage (
  day      date PRIMARY KEY,
  requests int  NOT NULL CHECK (requests > 0)
);
