CREATE TABLE IF NOT EXISTS campus_user_role (
    user_id VARCHAR(128) NOT NULL
        REFERENCES campus_user_projection(user_id) ON DELETE CASCADE,
    role VARCHAR(64) NOT NULL
        CHECK (role IN (
            'ACTIVITY_OWNER', 'VENUE_APPROVER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'
        )),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, role)
);

INSERT INTO campus_user_role (user_id, role)
SELECT user_id, role
FROM campus_user_projection
ON CONFLICT (user_id, role) DO NOTHING;

CREATE INDEX IF NOT EXISTS ix_campus_user_role_role
    ON campus_user_role(role, user_id);
