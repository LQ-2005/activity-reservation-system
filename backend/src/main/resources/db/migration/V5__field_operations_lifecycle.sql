ALTER TABLE approval_tasks
    DROP CONSTRAINT IF EXISTS approval_tasks_status_check;

ALTER TABLE approval_tasks
    ADD CONSTRAINT approval_tasks_status_check
    CHECK (status IN ('PENDING', 'APPROVED', 'NEEDS_CHANGE', 'REJECTED', 'CANCELLED'));

ALTER TABLE approval_task_history
    DROP CONSTRAINT IF EXISTS approval_task_history_status_check;

ALTER TABLE approval_task_history
    ADD CONSTRAINT approval_task_history_status_check
    CHECK (status IN ('PENDING', 'APPROVED', 'NEEDS_CHANGE', 'REJECTED', 'CANCELLED'));

CREATE INDEX IF NOT EXISTS ix_approval_tasks_application_version
    ON approval_tasks(application_id, payload_version, status);

CREATE INDEX IF NOT EXISTS ix_equipment_asset_key_state
    ON equipment_asset(equipment_key, state);
