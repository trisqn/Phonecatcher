-- CLOSED: a dispute closed without a moderator decision because its warning is no longer active
-- (withdrawn through another dispute, expired, or below the report threshold).
ALTER TABLE dispute DROP CONSTRAINT ck_dispute_status;
ALTER TABLE dispute ADD CONSTRAINT ck_dispute_status
    CHECK (status IN ('SUBMITTED', 'ACCEPTED', 'REJECTED', 'CLOSED'));

ALTER TABLE dispute DROP CONSTRAINT ck_dispute_review_state;
ALTER TABLE dispute ADD CONSTRAINT ck_dispute_review_state CHECK (
    (status = 'SUBMITTED' AND reviewer_id IS NULL AND reviewed_at IS NULL)
    OR (status IN ('ACCEPTED', 'REJECTED') AND reviewer_id IS NOT NULL AND reviewed_at IS NOT NULL)
    OR (status = 'CLOSED' AND reviewer_id IS NULL AND reviewed_at IS NOT NULL)
);

ALTER TABLE dispute DROP CONSTRAINT ck_dispute_review_comment;
ALTER TABLE dispute ADD CONSTRAINT ck_dispute_review_comment CHECK (
    (status = 'SUBMITTED' AND review_comment IS NULL)
    OR (status IN ('ACCEPTED', 'REJECTED', 'CLOSED') AND NULLIF(BTRIM(review_comment), '') IS NOT NULL)
);
