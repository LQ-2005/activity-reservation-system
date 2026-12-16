ALTER TABLE change_request_item
    ADD COLUMN IF NOT EXISTS decision_reason VARCHAR(1000);

UPDATE change_request_item i
SET decision_reason = c.reason
FROM activity_change_request c
WHERE i.change_request_id = c.id
  AND i.decided_by IS NOT NULL
  AND i.decision_reason IS NULL;

CREATE INDEX IF NOT EXISTS ix_change_request_item_decided
    ON change_request_item(change_request_id, decided_at DESC);
