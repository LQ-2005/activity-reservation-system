ALTER TABLE activity_applications
  ADD COLUMN activity_type varchar(40) NOT NULL DEFAULT 'OTHER',
  ADD COLUMN open_scope varchar(40) NOT NULL DEFAULT 'INTERNAL',
  ADD COLUMN risk_level varchar(40) NOT NULL DEFAULT 'LOW',
  ADD COLUMN expected_audience varchar(120) NOT NULL DEFAULT '组织成员',
  ADD COLUMN organizing_unit varchar(255),
  ADD COLUMN onsite_id varchar(128),
  ADD COLUMN conflict_reason text,
  ADD COLUMN source_evidence text;
UPDATE activity_applications SET onsite_id=owner_id,
    organizing_unit=(SELECT department FROM campus_user_projection WHERE user_id=owner_id);
CREATE INDEX ix_activity_onsite ON activity_applications(onsite_id, status);
ALTER TABLE approval_tasks ADD COLUMN basis text NOT NULL DEFAULT '原有资源审批';
ALTER TABLE approval_tasks DROP CONSTRAINT approval_tasks_required_role_check;
ALTER TABLE campus_user_projection DROP CONSTRAINT campus_user_projection_role_check;
ALTER TABLE campus_user_role DROP CONSTRAINT campus_user_role_role_check;
ALTER TABLE approval_tasks ADD CHECK (required_role IN
    ('ACTIVITY_OWNER','VENUE_APPROVER','EQUIPMENT_ADMIN','SYSTEM_ADMIN','ACTIVITY_REVIEWER','SAFETY_REVIEWER'));
ALTER TABLE campus_user_projection ADD CHECK (role IN
    ('ACTIVITY_OWNER','VENUE_APPROVER','EQUIPMENT_ADMIN','SYSTEM_ADMIN','ACTIVITY_REVIEWER','SAFETY_REVIEWER'));
ALTER TABLE campus_user_role ADD CHECK (role IN
    ('ACTIVITY_OWNER','VENUE_APPROVER','EQUIPMENT_ADMIN','SYSTEM_ADMIN','ACTIVITY_REVIEWER','SAFETY_REVIEWER'));

CREATE TABLE campus_source (
    code varchar(20) PRIMARY KEY,
    label varchar(80) NOT NULL,
    version bigint NOT NULL DEFAULT 1,
    synced_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    state varchar(20) NOT NULL DEFAULT 'READY' CHECK (state IN ('READY','STALE','OFFLINE','INVALID'))
);
INSERT INTO campus_source(code,label) VALUES
    ('IDENTITY','校园身份'),('VENUE','场地与教务排课'),('ASSET','设备资产'),('POLICY','活动审批政策');
CREATE TABLE campus_course (
    id uuid PRIMARY KEY,
    venue_key varchar(255) NOT NULL REFERENCES resource_catalog(resource_key),
    title varchar(100) NOT NULL,
    starts_at timestamp NOT NULL,
    ends_at timestamp NOT NULL CHECK (ends_at > starts_at)
);
CREATE INDEX ix_course_slot ON campus_course(venue_key, starts_at, ends_at);
