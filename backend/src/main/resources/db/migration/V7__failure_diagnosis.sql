-- Failure diagnosis.
--
-- The diagnosis of a failed delivery asks when its destination last took a delivery, and whether
-- it took others while this one failed. The deliveries that succeeded are found by destination,
-- the latest first. Only the worker writes to this index, when a delivery succeeds: a webhook that
-- arrives stores no delivery that succeeded.
CREATE INDEX deliveries_succeeded ON deliveries (destination_id, updated_at DESC)
  WHERE state = 'SUCCEEDED';

-- The explanation of a failed delivery that a model wrote, one for each delivery: the latest,
-- for the number of attempts that the delivery had then. It is kept so that it is not asked for
-- again, and it goes with its delivery. What went to the model (sent) is kept as it went, for the
-- disclosure: the prompts, with the data of the webhook as the redaction left it.
CREATE TABLE delivery_explanations (
  delivery_id   uuid        PRIMARY KEY REFERENCES deliveries(id) ON DELETE CASCADE,
  attempt_count int         NOT NULL CHECK (attempt_count > 0),
  answer        jsonb       NOT NULL,
  sent          jsonb       NOT NULL,
  model         text        NOT NULL,
  duration_ms   bigint      NOT NULL CHECK (duration_ms >= 0),
  requests      int         NOT NULL CHECK (requests > 0),
  input_tokens  bigint,
  output_tokens bigint,
  created_at    timestamptz NOT NULL
);
