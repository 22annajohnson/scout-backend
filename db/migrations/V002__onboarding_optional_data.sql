-- Explicit development migration, after V001; no automatic startup execution.
BEGIN;
ALTER TABLE app.onboarding_draft
    ADD COLUMN location_status text NOT NULL DEFAULT 'unset' CHECK(location_status IN ('unset','saved','skipped')),
    ADD COLUMN latitude double precision CHECK(latitude BETWEEN -90 AND 90 AND latitude=round(latitude::numeric,2)::double precision),
    ADD COLUMN longitude double precision CHECK(longitude BETWEEN -180 AND 180 AND longitude=round(longitude::numeric,2)::double precision),
    ADD COLUMN photo_status text NOT NULL DEFAULT 'unset' CHECK(photo_status IN ('unset','saved','skipped')),
    ADD COLUMN photo_id uuid,
    ADD CHECK((location_status='saved')=(latitude IS NOT NULL AND longitude IS NOT NULL)),
    ADD CHECK((latitude IS NULL)=(longitude IS NULL)),
    ADD CHECK((photo_status='saved')=(photo_id IS NOT NULL));
ALTER TABLE app.starter_profile
    ADD COLUMN latitude double precision CHECK(latitude BETWEEN -90 AND 90),
    ADD COLUMN longitude double precision CHECK(longitude BETWEEN -180 AND 180),
    ADD COLUMN photo_id uuid,
    ADD CHECK((latitude IS NULL)=(longitude IS NULL));
CREATE TABLE app.onboarding_photo (
    user_id uuid PRIMARY KEY,
    photo_id uuid NOT NULL,
    jpeg bytea NOT NULL CHECK(octet_length(jpeg) BETWEEN 1 AND 2097152),
    UNIQUE(user_id,photo_id)
);
REVOKE ALL ON app.onboarding_photo FROM PUBLIC;
GRANT SELECT,INSERT,UPDATE ON app.onboarding_photo TO scout_app_runtime;
ALTER TABLE app.onboarding_photo ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.onboarding_photo FORCE ROW LEVEL SECURITY;
CREATE POLICY actor_photo ON app.onboarding_photo TO scout_app_runtime
    USING(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid)
    WITH CHECK(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid);
ALTER TABLE app.onboarding_draft ADD FOREIGN KEY(user_id,photo_id) REFERENCES app.onboarding_photo(user_id,photo_id);
ALTER TABLE app.starter_profile ADD FOREIGN KEY(user_id,photo_id) REFERENCES app.onboarding_photo(user_id,photo_id);
COMMIT;
