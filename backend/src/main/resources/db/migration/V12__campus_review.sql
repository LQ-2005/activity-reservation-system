ALTER TABLE change_request_item DROP CONSTRAINT change_request_item_item_type_check;
ALTER TABLE change_request_item ADD CHECK (item_type IN ('VENUE','EQUIPMENT','TIME','OTHER','SAFETY'));
ALTER TABLE activity_applications ADD COLUMN reviewed_version bigint;
