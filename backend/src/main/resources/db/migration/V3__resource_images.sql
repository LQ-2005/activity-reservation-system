ALTER TABLE resource_catalog
    ADD COLUMN IF NOT EXISTS image_url VARCHAR(500);

COMMENT ON COLUMN resource_catalog.image_url
    IS 'Application-relative URL for the resource preview image';
