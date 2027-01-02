-- Failure diagnosis.
--
-- The diagnosis of a failed delivery asks when its destination last took a delivery, and whether
-- it took others while this one failed. The deliveries that succeeded are found by destination,
-- the latest first. Only the worker writes to this index, when a delivery succeeds: a webhook that
-- arrives stores no delivery that succeeded.
CREATE INDEX deliveries_succeeded ON deliveries (destination_id, updated_at DESC)
  WHERE state = 'SUCCEEDED';
