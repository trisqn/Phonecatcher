-- Supports listing a user's own disputes (GET /api/v1/disputes/mine).
-- The partial unique index on (warning_id, submitter_id) cannot serve this lookup because it
-- leads with warning_id and covers only SUBMITTED rows.
CREATE INDEX ix_dispute_submitter_id ON dispute (submitter_id);
