-- Explicit reviewed migration only. Does not publish existing private onboarding photos.
BEGIN;
-- Publication is an administrator-controlled projection, separate from private setup data.
CREATE TABLE app.swipe_profile (
    candidate_id uuid PRIMARY KEY,
    user_id uuid NOT NULL UNIQUE REFERENCES app.starter_profile(user_id),
    name text NOT NULL CHECK (char_length(name) BETWEEN 1 AND 80),
    age smallint NOT NULL CHECK (age BETWEEN 18 AND 150),
    introduction text CHECK (char_length(introduction) BETWEEN 1 AND 240),
    sport_id text NOT NULL CHECK (sport_id = 'pickleball'),
    development_profile boolean NOT NULL DEFAULT false,
    published boolean NOT NULL DEFAULT false,
    active boolean NOT NULL DEFAULT true
);
CREATE TABLE app.swipe_photo (
    candidate_id uuid NOT NULL REFERENCES app.swipe_profile(candidate_id) ON DELETE CASCADE,
    photo_id uuid NOT NULL UNIQUE,
    position smallint NOT NULL CHECK (position BETWEEN 0 AND 2),
    accessibility_label text NOT NULL CHECK (char_length(accessibility_label) BETWEEN 1 AND 240),
    jpeg bytea NOT NULL CHECK (octet_length(jpeg) BETWEEN 1 AND 2097152),
    PRIMARY KEY(candidate_id, photo_id),
    UNIQUE(candidate_id, position)
);
CREATE TABLE app.swipe_action (
    user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    candidate_id uuid NOT NULL REFERENCES app.swipe_profile(candidate_id),
    decision text NOT NULL CHECK (decision IN ('pass','like')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(user_id, candidate_id)
);
CREATE TABLE app.swipe_submission (
    user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    idempotency_key uuid NOT NULL,
    candidate_id uuid NOT NULL,
    decision text NOT NULL CHECK (decision IN ('pass','like')),
    PRIMARY KEY(user_id, idempotency_key),
    FOREIGN KEY(user_id, candidate_id) REFERENCES app.swipe_action(user_id, candidate_id)
);
REVOKE ALL ON app.swipe_profile, app.swipe_photo, app.swipe_action, app.swipe_submission FROM PUBLIC;
GRANT SELECT ON app.swipe_profile, app.swipe_photo TO scout_app_runtime;
GRANT SELECT, INSERT ON app.swipe_action, app.swipe_submission TO scout_app_runtime;
ALTER TABLE app.swipe_profile ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_profile FORCE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_photo ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_photo FORCE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_action ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_action FORCE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_submission ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_submission FORCE ROW LEVEL SECURITY;
CREATE POLICY published_candidates ON app.swipe_profile FOR SELECT TO scout_app_runtime
    USING (published AND active AND user_id <> NULLIF(current_setting('scout.actor', true),'')::uuid
        AND EXISTS (SELECT 1 FROM app.starter_profile WHERE user_id = NULLIF(current_setting('scout.actor', true),'')::uuid));
CREATE POLICY published_photos ON app.swipe_photo FOR SELECT TO scout_app_runtime
    USING (EXISTS (SELECT 1 FROM app.swipe_profile p WHERE p.candidate_id = swipe_photo.candidate_id));
CREATE POLICY own_actions ON app.swipe_action TO scout_app_runtime
    USING (user_id = NULLIF(current_setting('scout.actor', true),'')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('scout.actor', true),'')::uuid);
CREATE POLICY own_submissions ON app.swipe_submission TO scout_app_runtime
    USING (user_id = NULLIF(current_setting('scout.actor', true),'')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('scout.actor', true),'')::uuid);
COMMIT;
