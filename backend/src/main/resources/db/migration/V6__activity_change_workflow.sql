ALTER TABLE activity_change_request
    ADD COLUMN IF NOT EXISTS proposed_title VARCHAR(120),
    ADD COLUMN IF NOT EXISTS proposed_purpose VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS proposed_participant_count INTEGER,
    ADD COLUMN IF NOT EXISTS proposed_starts_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS proposed_ends_at TIMESTAMP;

ALTER TABLE activity_change_request
    DROP CONSTRAINT IF EXISTS activity_change_request_proposed_participant_check;

ALTER TABLE activity_change_request
    ADD CONSTRAINT activity_change_request_proposed_participant_check
    CHECK (proposed_participant_count IS NULL OR proposed_participant_count > 0);

ALTER TABLE activity_change_request
    DROP CONSTRAINT IF EXISTS activity_change_request_proposed_time_check;

ALTER TABLE activity_change_request
    ADD CONSTRAINT activity_change_request_proposed_time_check
    CHECK (
        proposed_starts_at IS NULL
        OR proposed_ends_at IS NULL
        OR proposed_ends_at > proposed_starts_at
    );

ALTER TABLE change_request_item
    ADD COLUMN IF NOT EXISTS decided_by VARCHAR(255),
    ADD COLUMN IF NOT EXISTS decided_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS ux_change_request_pending_application
    ON activity_change_request(application_id)
    WHERE status = 'PENDING';

CREATE INDEX IF NOT EXISTS ix_change_request_item_approval
    ON change_request_item(approval_status, item_type);
