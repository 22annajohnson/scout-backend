-- Explicit migration-owner operation after V004. No objects or existing bytes are moved.
BEGIN;
ALTER TABLE app.swipe_photo ALTER COLUMN jpeg DROP NOT NULL;
ALTER TABLE app.swipe_photo
    ADD COLUMN object_key text,
    ADD COLUMN object_sha256 text,
    ADD COLUMN object_bytes integer,
    ADD CONSTRAINT swipe_photo_source CHECK (
        (jpeg IS NOT NULL AND object_key IS NULL AND object_sha256 IS NULL AND object_bytes IS NULL)
        OR (jpeg IS NULL AND object_key IS NOT NULL AND object_sha256 IS NOT NULL
            AND object_bytes BETWEEN 1 AND 2097152 AND object_bytes IS NOT NULL
            AND object_sha256 ~ '^[0-9a-f]{64}$'
            AND object_key = 'development/' || object_sha256 || '.jpg')
    );
-- Existing SELECT-only runtime grants and actor-based RLS are unchanged.
COMMIT;
