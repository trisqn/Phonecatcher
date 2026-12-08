-- Optimistic locking for dispute reviews: two moderators cannot both decide the same dispute.
ALTER TABLE dispute ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
