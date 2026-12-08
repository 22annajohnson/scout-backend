-- Explicit migration, run by a migration owner only. Never run automatically at app startup.
BEGIN;
CREATE SCHEMA app;
REVOKE ALL ON SCHEMA app FROM PUBLIC;
CREATE ROLE scout_app_runtime NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS;
GRANT USAGE ON SCHEMA app TO scout_app_runtime;

CREATE TABLE app.onboarding_draft (
    user_id uuid PRIMARY KEY,
    revision bigint NOT NULL CHECK (revision > 0),
    current_step smallint NOT NULL CHECK (current_step BETWEEN 0 AND 5),
    reached_step smallint NOT NULL CHECK (reached_step BETWEEN current_step AND 5),
    first_name text CHECK (char_length(first_name) BETWEEN 1 AND 80),
    age smallint CHECK (age BETWEEN 18 AND 150),
    sport_id text CHECK (sport_id = 'pickleball'),
    completed_at timestamptz,
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (completed_at IS NULL OR (first_name IS NOT NULL AND age IS NOT NULL AND sport_id IS NOT NULL AND current_step = 5))
);
CREATE TABLE app.starter_profile (
    user_id uuid PRIMARY KEY,
    first_name text NOT NULL CHECK (char_length(first_name) BETWEEN 1 AND 80),
    age smallint NOT NULL CHECK (age BETWEEN 18 AND 150),
    sport_id text NOT NULL CHECK (sport_id = 'pickleball'),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE app.onboarding_submission (
    user_id uuid NOT NULL,
    idempotency_key uuid NOT NULL,
    request_sha256 char(64) NOT NULL,
    result_json jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, idempotency_key)
);
REVOKE ALL ON ALL TABLES IN SCHEMA app FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE ON app.onboarding_draft TO scout_app_runtime;
GRANT SELECT, INSERT ON app.starter_profile, app.onboarding_submission TO scout_app_runtime;
-- Defense in depth: even restricted runtime queries must set the actor inside their transaction.
ALTER TABLE app.onboarding_draft ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.onboarding_draft FORCE ROW LEVEL SECURITY;
ALTER TABLE app.starter_profile ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.starter_profile FORCE ROW LEVEL SECURITY;
ALTER TABLE app.onboarding_submission ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.onboarding_submission FORCE ROW LEVEL SECURITY;
CREATE POLICY actor_draft ON app.onboarding_draft TO scout_app_runtime
    USING (user_id = NULLIF(current_setting('scout.actor', true), '')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('scout.actor', true), '')::uuid);
CREATE POLICY actor_profile ON app.starter_profile TO scout_app_runtime
    USING (user_id = NULLIF(current_setting('scout.actor', true), '')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('scout.actor', true), '')::uuid);
CREATE POLICY actor_submission ON app.onboarding_submission TO scout_app_runtime
    USING (user_id = NULLIF(current_setting('scout.actor', true), '')::uuid)
    WITH CHECK (user_id = NULLIF(current_setting('scout.actor', true), '')::uuid);
COMMIT;
