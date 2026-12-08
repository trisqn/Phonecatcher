-- Optimistic locking for category updates: an administrator editing an outdated copy of a
-- category gets a conflict instead of silently overwriting another administrator's change.
ALTER TABLE fraud_category ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
