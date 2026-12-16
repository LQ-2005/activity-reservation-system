CREATE TABLE IF NOT EXISTS user_notification (
    id UUID PRIMARY KEY,
    recipient_id VARCHAR(255) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    title VARCHAR(255) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    related_application_id UUID
        REFERENCES activity_applications(id) ON DELETE SET NULL,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_user_notification_recipient_created
    ON user_notification(recipient_id, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_user_notification_unread
    ON user_notification(recipient_id, read_at)
    WHERE read_at IS NULL;
