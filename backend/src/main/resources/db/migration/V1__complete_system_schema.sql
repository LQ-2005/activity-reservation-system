-- Complete relational baseline for the campus activity reservation system.
-- Existing installations are baselined at version 0 and upgraded by the
-- IF NOT EXISTS/ALTER sections in this migration.

CREATE TABLE IF NOT EXISTS resource_catalog (
    resource_key VARCHAR(255) PRIMARY KEY,
    resource_type VARCHAR(32) NOT NULL
        CHECK (resource_type IN ('VENUE', 'EQUIPMENT')),
    resource_code VARCHAR(128) NOT NULL,
    name VARCHAR(255) NOT NULL,
    location VARCHAR(255),
    capacity INTEGER,
    opening_time TIME,
    closing_time TIME,
    physical_quantity INTEGER NOT NULL DEFAULT 1 CHECK (physical_quantity >= 0),
    maintenance_count INTEGER NOT NULL DEFAULT 0 CHECK (maintenance_count >= 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    entity_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (resource_type, resource_code)
);

CREATE TABLE IF NOT EXISTS campus_user_projection (
    user_id VARCHAR(128) PRIMARY KEY,
    display_name VARCHAR(255) NOT NULL,
    department VARCHAR(255),
    role VARCHAR(64) NOT NULL
        CHECK (role IN ('ACTIVITY_OWNER', 'VENUE_APPROVER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    last_synced_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    raw_payload JSONB
);

CREATE TABLE IF NOT EXISTS campus_user_resource_scope (
    id UUID PRIMARY KEY,
    user_id VARCHAR(128) NOT NULL REFERENCES campus_user_projection(user_id) ON DELETE CASCADE,
    resource_key VARCHAR(255) NOT NULL REFERENCES resource_catalog(resource_key),
    permission VARCHAR(32) NOT NULL
        CHECK (permission IN ('VIEW', 'APPROVE', 'MANAGE')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_id, resource_key, permission)
);

CREATE TABLE IF NOT EXISTS campus_door_permission (
    id UUID PRIMARY KEY,
    user_id VARCHAR(128) NOT NULL REFERENCES campus_user_projection(user_id) ON DELETE CASCADE,
    venue_resource_key VARCHAR(255) NOT NULL REFERENCES resource_catalog(resource_key),
    external_permission_id VARCHAR(255),
    valid_from TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    valid_until TIMESTAMPTZ,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CHECK (valid_until IS NULL OR valid_until > valid_from)
);

CREATE TABLE IF NOT EXISTS activity_applications (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    title VARCHAR(255) NOT NULL,
    purpose VARCHAR(1000) NOT NULL,
    participant_count INTEGER NOT NULL CHECK (participant_count > 0),
    starts_at TIMESTAMP NOT NULL,
    ends_at TIMESTAMP NOT NULL,
    status VARCHAR(255) NOT NULL
        CHECK (status IN (
            'DRAFT', 'PENDING_APPROVAL', 'NEEDS_CHANGE', 'CONFLICT_PENDING',
            'CONFIRMED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'CANCELLED'
        )),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    entity_version BIGINT NOT NULL DEFAULT 0,
    CHECK (ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS resource_demands (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL,
    resource_type VARCHAR(255) NOT NULL
        CHECK (resource_type IN ('VENUE', 'EQUIPMENT')),
    resource_code VARCHAR(255) NOT NULL,
    resource_key VARCHAR(255) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    starts_at TIMESTAMP NOT NULL,
    ends_at TIMESTAMP NOT NULL,
    CHECK (ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS approval_tasks (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL,
    resource_type VARCHAR(255) NOT NULL
        CHECK (resource_type IN ('VENUE', 'EQUIPMENT')),
    resource_key VARCHAR(255) NOT NULL,
    required_role VARCHAR(255) NOT NULL
        CHECK (required_role IN (
            'ACTIVITY_OWNER', 'VENUE_APPROVER', 'EQUIPMENT_ADMIN', 'SYSTEM_ADMIN'
        )),
    status VARCHAR(255) NOT NULL
        CHECK (status IN ('PENDING', 'APPROVED', 'NEEDS_CHANGE', 'REJECTED')),
    decided_by VARCHAR(255),
    reason VARCHAR(1000),
    payload_version INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    decided_at TIMESTAMPTZ,
    entity_version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS resource_commitments (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL,
    status VARCHAR(255) NOT NULL
        CHECK (status IN ('ACTIVE', 'RELEASED')),
    created_at TIMESTAMPTZ NOT NULL,
    released_at TIMESTAMPTZ,
    released_by VARCHAR(255),
    release_reason VARCHAR(1000)
);

CREATE TABLE IF NOT EXISTS resource_allocations (
    id UUID PRIMARY KEY,
    commitment_id UUID NOT NULL,
    resource_key VARCHAR(255) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    starts_at TIMESTAMP NOT NULL,
    ends_at TIMESTAMP NOT NULL,
    CHECK (ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS resource_locks (
    resource_key VARCHAR(255) PRIMARY KEY,
    entity_version BIGINT NOT NULL DEFAULT 0
);

-- A released commitment must not prevent a replacement commitment after a
-- successful change. Keep only the active version unique.
DO $$
DECLARE
    constraint_name TEXT;
BEGIN
    FOR constraint_name IN
        SELECT con.conname
        FROM pg_constraint con
        WHERE con.conrelid = 'resource_commitments'::regclass
          AND con.contype = 'u'
          AND pg_get_constraintdef(con.oid) = 'UNIQUE (application_id)'
    LOOP
        EXECUTE format(
            'ALTER TABLE resource_commitments DROP CONSTRAINT %I',
            constraint_name
        );
    END LOOP;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS ux_resource_commitments_active_application
    ON resource_commitments(application_id)
    WHERE status = 'ACTIVE';

-- Populate the catalog before adding resource-key foreign keys to legacy rows.
INSERT INTO resource_catalog (
    resource_key, resource_type, resource_code, name, location,
    capacity, opening_time, closing_time, physical_quantity, maintenance_count
) VALUES
    ('VENUE:A201', 'VENUE', 'A201', 'A201 多功能教室', 'A 教学楼', 80, '08:00', '22:00', 1, 0),
    ('VENUE:B305', 'VENUE', 'B305', 'B305 报告厅', 'B 教学楼', 180, '08:00', '22:00', 1, 0),
    ('VENUE:AUDITORIUM', 'VENUE', 'AUDITORIUM', '大学生活动中心报告厅', '大学生活动中心', 420, '09:00', '21:30', 1, 0),
    ('EQUIPMENT:projector', 'EQUIPMENT', 'projector', '移动投影仪', '现代教育技术中心', NULL, NULL, NULL, 8, 1),
    ('EQUIPMENT:wireless-microphone', 'EQUIPMENT', 'wireless-microphone', '无线话筒', '现代教育技术中心', NULL, NULL, NULL, 12, 0),
    ('EQUIPMENT:speaker', 'EQUIPMENT', 'speaker', '便携音箱', '现代教育技术中心', NULL, NULL, NULL, 5, 1),
    ('EQUIPMENT:table', 'EQUIPMENT', 'table', '折叠桌', '现代教育技术中心', NULL, NULL, NULL, 20, 0)
ON CONFLICT (resource_key) DO NOTHING;

INSERT INTO resource_catalog (
    resource_key, resource_type, resource_code, name,
    capacity, physical_quantity, maintenance_count
)
SELECT
    item.resource_key,
    split_part(item.resource_key, ':', 1),
    split_part(item.resource_key, ':', 2),
    item.resource_key,
    NULL,
    1,
    0
FROM (
    SELECT resource_key FROM resource_demands
    UNION
    SELECT resource_key FROM resource_allocations
    UNION
    SELECT resource_key FROM resource_locks
) item
WHERE split_part(item.resource_key, ':', 1) IN ('VENUE', 'EQUIPMENT')
ON CONFLICT (resource_key) DO NOTHING;

ALTER TABLE resource_demands
    ADD CONSTRAINT fk_resource_demands_catalog
    FOREIGN KEY (resource_key) REFERENCES resource_catalog(resource_key) ON DELETE RESTRICT;

ALTER TABLE approval_tasks
    ADD CONSTRAINT fk_approval_tasks_application
    FOREIGN KEY (application_id) REFERENCES activity_applications(id) ON DELETE RESTRICT;

ALTER TABLE approval_tasks
    ADD CONSTRAINT fk_approval_tasks_catalog
    FOREIGN KEY (resource_key) REFERENCES resource_catalog(resource_key) ON DELETE RESTRICT;

ALTER TABLE resource_commitments
    ADD CONSTRAINT fk_resource_commitments_application
    FOREIGN KEY (application_id) REFERENCES activity_applications(id) ON DELETE RESTRICT;

ALTER TABLE resource_allocations
    ADD CONSTRAINT fk_resource_allocations_catalog
    FOREIGN KEY (resource_key) REFERENCES resource_catalog(resource_key) ON DELETE RESTRICT;

ALTER TABLE resource_locks
    ADD CONSTRAINT fk_resource_locks_catalog
    FOREIGN KEY (resource_key) REFERENCES resource_catalog(resource_key) ON DELETE RESTRICT;

-- Add the application and commitment foreign keys only if an equivalent
-- constraint is not already present.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'resource_demands'::regclass
          AND contype = 'f'
          AND pg_get_constraintdef(oid) LIKE
              'FOREIGN KEY (application_id) REFERENCES activity_applications(id)%'
    ) THEN
        ALTER TABLE resource_demands
            ADD CONSTRAINT fk_resource_demands_application
            FOREIGN KEY (application_id)
            REFERENCES activity_applications(id) ON DELETE RESTRICT;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'resource_allocations'::regclass
          AND contype = 'f'
          AND pg_get_constraintdef(oid) LIKE
              'FOREIGN KEY (commitment_id) REFERENCES resource_commitments(id)%'
    ) THEN
        ALTER TABLE resource_allocations
            ADD CONSTRAINT fk_resource_allocations_commitment
            FOREIGN KEY (commitment_id)
            REFERENCES resource_commitments(id) ON DELETE CASCADE;
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS equipment_asset (
    id UUID PRIMARY KEY,
    equipment_key VARCHAR(255) NOT NULL REFERENCES resource_catalog(resource_key),
    asset_code VARCHAR(128) NOT NULL UNIQUE,
    serial_number VARCHAR(255),
    state VARCHAR(32) NOT NULL
        CHECK (state IN (
            'AVAILABLE', 'RESERVED', 'LOANED', 'MAINTENANCE',
            'BROKEN', 'MISSING', 'RETIRED'
        )),
    current_location VARCHAR(255),
    acquired_at DATE,
    notes VARCHAR(1000),
    entity_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS booking_rule (
    id UUID PRIMARY KEY,
    resource_key VARCHAR(255) REFERENCES resource_catalog(resource_key),
    version INTEGER NOT NULL CHECK (version > 0),
    cancel_deadline_minutes INTEGER NOT NULL DEFAULT 120 CHECK (cancel_deadline_minutes >= 0),
    check_in_open_minutes_before INTEGER NOT NULL DEFAULT 30 CHECK (check_in_open_minutes_before >= 0),
    check_in_close_minutes_after INTEGER NOT NULL DEFAULT 15 CHECK (check_in_close_minutes_after >= 0),
    equipment_return_grace_minutes INTEGER NOT NULL DEFAULT 30 CHECK (equipment_return_grace_minutes >= 0),
    setup_buffer_minutes INTEGER NOT NULL DEFAULT 0 CHECK (setup_buffer_minutes >= 0),
    cleanup_buffer_minutes INTEGER NOT NULL DEFAULT 0 CHECK (cleanup_buffer_minutes >= 0),
    minimum_notice_minutes INTEGER NOT NULL DEFAULT 0 CHECK (minimum_notice_minutes >= 0),
    maximum_advance_days INTEGER NOT NULL DEFAULT 90 CHECK (maximum_advance_days > 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    effective_from TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    effective_until TIMESTAMPTZ,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE NULLS NOT DISTINCT (resource_key, version)
);

CREATE TABLE IF NOT EXISTS booking_rule_snapshot (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL UNIQUE
        REFERENCES activity_applications(id) ON DELETE RESTRICT,
    rule_version INTEGER NOT NULL,
    snapshot JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS activity_status_history (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL
        REFERENCES activity_applications(id) ON DELETE RESTRICT,
    from_status VARCHAR(255),
    to_status VARCHAR(255) NOT NULL,
    actor_id VARCHAR(255) NOT NULL,
    reason VARCHAR(1000),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS approval_task_history (
    id UUID PRIMARY KEY,
    approval_task_id UUID NOT NULL
        REFERENCES approval_tasks(id) ON DELETE CASCADE,
    revision INTEGER NOT NULL CHECK (revision > 0),
    status VARCHAR(255) NOT NULL
        CHECK (status IN ('PENDING', 'APPROVED', 'NEEDS_CHANGE', 'REJECTED')),
    decided_by VARCHAR(255),
    reason VARCHAR(1000),
    payload_version INTEGER NOT NULL,
    decided_at TIMESTAMPTZ,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (approval_task_id, revision)
);

CREATE TABLE IF NOT EXISTS activity_change_request (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL
        REFERENCES activity_applications(id) ON DELETE RESTRICT,
    requested_by VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL
        CHECK (status IN ('PENDING', 'NEEDS_CHANGE', 'REJECTED', 'EFFECTIVE', 'FAILED')),
    reason VARCHAR(1000),
    requested_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMPTZ,
    entity_version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS change_request_item (
    id UUID PRIMARY KEY,
    change_request_id UUID NOT NULL
        REFERENCES activity_change_request(id) ON DELETE CASCADE,
    item_type VARCHAR(32) NOT NULL
        CHECK (item_type IN ('VENUE', 'EQUIPMENT', 'TIME', 'OTHER')),
    old_resource_key VARCHAR(255) REFERENCES resource_catalog(resource_key),
    new_resource_key VARCHAR(255) REFERENCES resource_catalog(resource_key),
    old_quantity INTEGER CHECK (old_quantity IS NULL OR old_quantity > 0),
    new_quantity INTEGER CHECK (new_quantity IS NULL OR new_quantity > 0),
    old_starts_at TIMESTAMP,
    old_ends_at TIMESTAMP,
    new_starts_at TIMESTAMP,
    new_ends_at TIMESTAMP,
    approval_status VARCHAR(32) NOT NULL DEFAULT 'PENDING'
        CHECK (approval_status IN ('PENDING', 'APPROVED', 'NEEDS_CHANGE', 'REJECTED')),
    CHECK (old_ends_at IS NULL OR old_starts_at IS NULL OR old_ends_at > old_starts_at),
    CHECK (new_ends_at IS NULL OR new_starts_at IS NULL OR new_ends_at > new_starts_at)
);

CREATE TABLE IF NOT EXISTS check_in_record (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL UNIQUE
        REFERENCES activity_applications(id) ON DELETE RESTRICT,
    venue_resource_key VARCHAR(255) NOT NULL
        REFERENCES resource_catalog(resource_key),
    checked_in_by VARCHAR(255) NOT NULL,
    checked_in_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    attendee_count INTEGER CHECK (attendee_count IS NULL OR attendee_count >= 0),
    door_access_granted BOOLEAN NOT NULL,
    door_access_reference VARCHAR(255),
    notes VARCHAR(1000)
);

CREATE TABLE IF NOT EXISTS equipment_loan (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL
        REFERENCES activity_applications(id) ON DELETE RESTRICT,
    allocation_id UUID REFERENCES resource_allocations(id) ON DELETE RESTRICT,
    asset_id UUID NOT NULL REFERENCES equipment_asset(id) ON DELETE RESTRICT,
    equipment_key VARCHAR(255) NOT NULL REFERENCES resource_catalog(resource_key),
    borrower_id VARCHAR(255) NOT NULL,
    checked_out_by VARCHAR(255) NOT NULL,
    checked_out_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    due_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(32) NOT NULL
        CHECK (status IN (
            'PENDING_CHECKOUT', 'CHECKED_OUT', 'RETURNED',
            'OVERDUE', 'EXCEPTION', 'CANCELLED'
        )),
    notes VARCHAR(1000),
    entity_version BIGINT NOT NULL DEFAULT 0,
    CHECK (due_at > checked_out_at)
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_equipment_loan_active_asset
    ON equipment_loan(asset_id)
    WHERE status IN ('CHECKED_OUT', 'OVERDUE');

CREATE TABLE IF NOT EXISTS equipment_return (
    id UUID PRIMARY KEY,
    loan_id UUID NOT NULL UNIQUE
        REFERENCES equipment_loan(id) ON DELETE RESTRICT,
    returned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    received_by VARCHAR(255) NOT NULL,
    condition_status VARCHAR(32) NOT NULL
        CHECK (condition_status IN ('GOOD', 'DAMAGED', 'MISSING', 'INCOMPLETE')),
    issue_description VARCHAR(1000),
    accepted BOOLEAN NOT NULL,
    asset_state_after VARCHAR(32) NOT NULL
        CHECK (asset_state_after IN (
            'AVAILABLE', 'MAINTENANCE', 'BROKEN', 'MISSING', 'RETIRED'
        ))
);

CREATE TABLE IF NOT EXISTS equipment_maintenance (
    id UUID PRIMARY KEY,
    asset_id UUID NOT NULL REFERENCES equipment_asset(id) ON DELETE RESTRICT,
    maintenance_type VARCHAR(32) NOT NULL
        CHECK (maintenance_type IN ('PREVENTIVE', 'REPAIR', 'INSPECTION', 'RETIREMENT')),
    status VARCHAR(32) NOT NULL
        CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ,
    description VARCHAR(1000),
    handled_by VARCHAR(255),
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (ends_at IS NULL OR ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS notification_outbox (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    recipient_id VARCHAR(255),
    payload JSONB NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED', 'DEAD')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at TIMESTAMPTZ,
    last_error VARCHAR(2000)
);

CREATE TABLE IF NOT EXISTS operation_audit (
    id BIGSERIAL PRIMARY KEY,
    actor_id VARCHAR(255) NOT NULL,
    action VARCHAR(128) NOT NULL,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    before_state JSONB,
    after_state JSONB,
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS idempotency_record (
    actor_id VARCHAR(255) NOT NULL,
    operation VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(255) NOT NULL,
    request_hash VARCHAR(128) NOT NULL,
    resource_type VARCHAR(64),
    resource_id UUID,
    response_code INTEGER,
    response_body JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (actor_id, operation, idempotency_key)
);

CREATE TABLE IF NOT EXISTS activity_template (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    default_participant_count INTEGER
        CHECK (default_participant_count IS NULL OR default_participant_count > 0),
    setup_buffer_minutes INTEGER NOT NULL DEFAULT 0 CHECK (setup_buffer_minutes >= 0),
    cleanup_buffer_minutes INTEGER NOT NULL DEFAULT 0 CHECK (cleanup_buffer_minutes >= 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    usage_count INTEGER NOT NULL DEFAULT 0 CHECK (usage_count >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, name)
);

CREATE TABLE IF NOT EXISTS activity_template_resource (
    id UUID PRIMARY KEY,
    template_id UUID NOT NULL
        REFERENCES activity_template(id) ON DELETE CASCADE,
    resource_key VARCHAR(255) NOT NULL
        REFERENCES resource_catalog(resource_key),
    quantity INTEGER NOT NULL DEFAULT 1 CHECK (quantity > 0),
    setup_buffer_minutes INTEGER NOT NULL DEFAULT 0 CHECK (setup_buffer_minutes >= 0),
    cleanup_buffer_minutes INTEGER NOT NULL DEFAULT 0 CHECK (cleanup_buffer_minutes >= 0),
    UNIQUE (template_id, resource_key)
);

CREATE TABLE IF NOT EXISTS waitlist_request (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    starts_at TIMESTAMP NOT NULL,
    ends_at TIMESTAMP NOT NULL,
    participant_count INTEGER NOT NULL CHECK (participant_count > 0),
    status VARCHAR(32) NOT NULL
        CHECK (status IN (
            'WAITING', 'NOTIFIED', 'CONVERTED', 'EXPIRED', 'CLOSED', 'CANCELLED'
        )),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,
    CHECK (ends_at > starts_at)
);

CREATE TABLE IF NOT EXISTS waitlist_resource_need (
    id UUID PRIMARY KEY,
    waitlist_request_id UUID NOT NULL
        REFERENCES waitlist_request(id) ON DELETE CASCADE,
    resource_key VARCHAR(255) NOT NULL
        REFERENCES resource_catalog(resource_key),
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    UNIQUE (waitlist_request_id, resource_key)
);

CREATE TABLE IF NOT EXISTS waitlist_match (
    id UUID PRIMARY KEY,
    waitlist_request_id UUID NOT NULL
        REFERENCES waitlist_request(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL
        CHECK (status IN ('MATCHED', 'NOTIFIED', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    matched_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    notified_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ,
    resulting_application_id UUID
        REFERENCES activity_applications(id) ON DELETE SET NULL,
    notes VARCHAR(1000)
);

CREATE TABLE IF NOT EXISTS agent_planning_session (
    id UUID PRIMARY KEY,
    owner_id VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL
        CHECK (status IN ('ACTIVE', 'EXPIRED', 'CONVERTED', 'FAILED')),
    raw_request TEXT NOT NULL,
    extracted_conditions JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS agent_candidate_snapshot (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL
        REFERENCES agent_planning_session(id) ON DELETE CASCADE,
    venue_resource_key VARCHAR(255) REFERENCES resource_catalog(resource_key),
    equipment_plan JSONB NOT NULL,
    explanation TEXT,
    eligible BOOLEAN NOT NULL,
    rank_order INTEGER NOT NULL CHECK (rank_order > 0),
    snapshot_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    selected BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (session_id, rank_order)
);

CREATE TABLE IF NOT EXISTS resource_usage_daily (
    usage_date DATE NOT NULL,
    resource_key VARCHAR(255) NOT NULL
        REFERENCES resource_catalog(resource_key),
    booking_count INTEGER NOT NULL DEFAULT 0 CHECK (booking_count >= 0),
    allocated_quantity INTEGER NOT NULL DEFAULT 0 CHECK (allocated_quantity >= 0),
    occupied_minutes INTEGER NOT NULL DEFAULT 0 CHECK (occupied_minutes >= 0),
    loan_count INTEGER NOT NULL DEFAULT 0 CHECK (loan_count >= 0),
    exception_count INTEGER NOT NULL DEFAULT 0 CHECK (exception_count >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (usage_date, resource_key)
);

-- Projection data for the simulated campus directory.
INSERT INTO campus_user_projection (user_id, display_name, department, role)
VALUES
    ('u-student-001', '林晓', '学生社团联合会', 'ACTIVITY_OWNER'),
    ('u-venue-approver-001', '场馆管理员', '场馆管理中心', 'VENUE_APPROVER'),
    ('u-equipment-admin-001', '设备管理员', '现代教育技术中心', 'EQUIPMENT_ADMIN'),
    ('u-admin-001', '系统管理员', '信息化办公室', 'SYSTEM_ADMIN')
ON CONFLICT (user_id) DO UPDATE SET
    display_name = EXCLUDED.display_name,
    department = EXCLUDED.department,
    role = EXCLUDED.role,
    active = TRUE,
    last_synced_at = CURRENT_TIMESTAMP;

INSERT INTO campus_user_resource_scope (id, user_id, resource_key, permission)
VALUES
    ('00000000-0000-0000-0000-000000000101', 'u-venue-approver-001', 'VENUE:A201', 'APPROVE'),
    ('00000000-0000-0000-0000-000000000102', 'u-venue-approver-001', 'VENUE:B305', 'APPROVE'),
    ('00000000-0000-0000-0000-000000000103', 'u-venue-approver-001', 'VENUE:AUDITORIUM', 'APPROVE'),
    ('00000000-0000-0000-0000-000000000201', 'u-equipment-admin-001', 'EQUIPMENT:projector', 'MANAGE'),
    ('00000000-0000-0000-0000-000000000202', 'u-equipment-admin-001', 'EQUIPMENT:wireless-microphone', 'MANAGE'),
    ('00000000-0000-0000-0000-000000000203', 'u-equipment-admin-001', 'EQUIPMENT:speaker', 'MANAGE'),
    ('00000000-0000-0000-0000-000000000204', 'u-equipment-admin-001', 'EQUIPMENT:table', 'MANAGE')
ON CONFLICT (id) DO NOTHING;

INSERT INTO campus_door_permission (id, user_id, venue_resource_key)
VALUES
    ('00000000-0000-0000-0000-000000000301', 'u-student-001', 'VENUE:A201'),
    ('00000000-0000-0000-0000-000000000302', 'u-student-001', 'VENUE:B305'),
    ('00000000-0000-0000-0000-000000000303', 'u-student-001', 'VENUE:AUDITORIUM'),
    ('00000000-0000-0000-0000-000000000311', 'u-venue-approver-001', 'VENUE:A201'),
    ('00000000-0000-0000-0000-000000000312', 'u-venue-approver-001', 'VENUE:B305'),
    ('00000000-0000-0000-0000-000000000313', 'u-venue-approver-001', 'VENUE:AUDITORIUM'),
    ('00000000-0000-0000-0000-000000000321', 'u-equipment-admin-001', 'VENUE:A201'),
    ('00000000-0000-0000-0000-000000000322', 'u-equipment-admin-001', 'VENUE:B305'),
    ('00000000-0000-0000-0000-000000000323', 'u-equipment-admin-001', 'VENUE:AUDITORIUM'),
    ('00000000-0000-0000-0000-000000000331', 'u-admin-001', 'VENUE:A201'),
    ('00000000-0000-0000-0000-000000000332', 'u-admin-001', 'VENUE:B305'),
    ('00000000-0000-0000-0000-000000000333', 'u-admin-001', 'VENUE:AUDITORIUM')
ON CONFLICT (id) DO NOTHING;

INSERT INTO booking_rule (
    id, resource_key, version, created_by
) VALUES (
    '00000000-0000-0000-0000-000000000401', NULL, 1, 'system'
)
ON CONFLICT (id) DO NOTHING;

CREATE INDEX IF NOT EXISTS ix_activity_applications_owner_created
    ON activity_applications(owner_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_activity_applications_status_starts
    ON activity_applications(status, starts_at);
CREATE INDEX IF NOT EXISTS ix_resource_demands_application
    ON resource_demands(application_id);
CREATE INDEX IF NOT EXISTS ix_approval_tasks_application_status
    ON approval_tasks(application_id, status);
CREATE INDEX IF NOT EXISTS ix_approval_tasks_role_status
    ON approval_tasks(required_role, status, created_at);
CREATE INDEX IF NOT EXISTS ix_resource_allocations_resource_time
    ON resource_allocations(resource_key, starts_at, ends_at);
CREATE INDEX IF NOT EXISTS ix_resource_allocations_commitment
    ON resource_allocations(commitment_id);
CREATE INDEX IF NOT EXISTS ix_activity_status_history_application
    ON activity_status_history(application_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS ix_change_request_application
    ON activity_change_request(application_id, requested_at DESC);
CREATE INDEX IF NOT EXISTS ix_check_in_application
    ON check_in_record(application_id);
CREATE INDEX IF NOT EXISTS ix_equipment_loan_application
    ON equipment_loan(application_id, status);
CREATE INDEX IF NOT EXISTS ix_equipment_loan_borrower
    ON equipment_loan(borrower_id, status);
CREATE INDEX IF NOT EXISTS ix_equipment_maintenance_asset_time
    ON equipment_maintenance(asset_id, starts_at, ends_at);
CREATE INDEX IF NOT EXISTS ix_notification_outbox_dispatch
    ON notification_outbox(status, available_at);
CREATE INDEX IF NOT EXISTS ix_notification_outbox_aggregate
    ON notification_outbox(aggregate_type, aggregate_id);
CREATE INDEX IF NOT EXISTS ix_operation_audit_aggregate
    ON operation_audit(aggregate_type, aggregate_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_operation_audit_actor
    ON operation_audit(actor_id, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_idempotency_record_expiry
    ON idempotency_record(expires_at);
CREATE INDEX IF NOT EXISTS ix_activity_template_owner
    ON activity_template(owner_id, active);
CREATE INDEX IF NOT EXISTS ix_waitlist_request_window
    ON waitlist_request(status, starts_at, ends_at);
CREATE INDEX IF NOT EXISTS ix_planning_session_owner
    ON agent_planning_session(owner_id, status, expires_at);

COMMENT ON TABLE resource_catalog IS 'Venue and equipment-type catalog projection';
COMMENT ON TABLE equipment_asset IS 'Individual trackable equipment assets';
COMMENT ON TABLE resource_commitments IS 'Single authoritative resource commitment for an activity';
COMMENT ON TABLE operation_audit IS 'Append-only business operation audit trail';
COMMENT ON TABLE notification_outbox IS 'Transactional outbox for reliable notifications';
COMMENT ON TABLE idempotency_record IS 'Scoped idempotency results for business commands';
