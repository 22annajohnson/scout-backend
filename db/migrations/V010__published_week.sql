BEGIN;
-- Existing publications stay overlap-only. A new full publish replaces consent.
ALTER TABLE app.swipe_profile ADD COLUMN week_visible boolean NOT NULL DEFAULT false;
CREATE FUNCTION app.record_week_visibility() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
    UPDATE app.swipe_profile SET week_visible =
        COALESCE(current_setting('scout.publish_week',true)='week-v2',false)
    WHERE candidate_id=NEW.candidate_id AND user_id=NEW.user_id;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.record_week_visibility() FROM PUBLIC,scout_app_runtime;
-- Radius-only edits update the snapshot without replacing a publication revision.
CREATE TRIGGER record_week_visibility AFTER INSERT OR UPDATE OF revision
ON app.player_profile_publication FOR EACH ROW EXECUTE FUNCTION app.record_week_visibility();
COMMIT;
