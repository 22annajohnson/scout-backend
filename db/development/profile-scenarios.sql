-- DEVELOPMENT ONLY. Installed by the reviewed seed command, never a production migration.
CREATE TABLE IF NOT EXISTS app.development_seed_player (
 user_id uuid PRIMARY KEY REFERENCES app.starter_profile(user_id),
 candidate_id uuid NOT NULL UNIQUE REFERENCES app.swipe_profile(candidate_id),
 incoming_like boolean NOT NULL, scenario text NOT NULL
);
REVOKE ALL ON app.development_seed_player FROM PUBLIC,scout_app_runtime;
CREATE OR REPLACE FUNCTION app.seed_profile_incoming(actor uuid) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,app AS $$
DECLARE target uuid;
BEGIN
 IF current_setting('scout.development_players',true) IS DISTINCT FROM 'true' THEN RETURN; END IF;
 SELECT p.candidate_id INTO target FROM app.player_profile_publication b JOIN app.swipe_profile p USING(candidate_id)
 WHERE b.user_id=actor AND p.published AND p.active AND NOT p.development_profile;
 IF target IS NULL THEN RETURN; END IF;
 INSERT INTO app.swipe_action(user_id,candidate_id,decision)
 SELECT s.user_id,target,'like' FROM app.development_seed_player s JOIN app.swipe_profile p ON p.candidate_id=s.candidate_id
 WHERE s.incoming_like AND p.development_profile AND p.published AND p.active AND p.profile_data IS NOT NULL
 ON CONFLICT(user_id,candidate_id) DO NOTHING;
 INSERT INTO app.swipe_like(sender_user_id,recipient_user_id,candidate_id)
 SELECT s.user_id,actor,target FROM app.development_seed_player s JOIN app.swipe_profile p ON p.candidate_id=s.candidate_id
 JOIN app.swipe_action a ON a.user_id=s.user_id AND a.candidate_id=target AND a.decision='like'
 WHERE s.incoming_like AND p.development_profile AND p.published AND p.active AND p.profile_data IS NOT NULL
 ON CONFLICT(sender_user_id,recipient_user_id) DO NOTHING;
END $$;
REVOKE ALL ON FUNCTION app.seed_profile_incoming(uuid) FROM PUBLIC,scout_app_runtime;
CREATE OR REPLACE FUNCTION app.seed_new_profile_scenario() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,app AS $$
BEGIN PERFORM app.seed_profile_incoming(NEW.user_id);RETURN NEW;END $$;
REVOKE ALL ON FUNCTION app.seed_new_profile_scenario() FROM PUBLIC,scout_app_runtime;
DROP TRIGGER IF EXISTS development_first_publication ON app.player_profile_publication;
CREATE TRIGGER development_first_publication AFTER INSERT ON app.player_profile_publication
 FOR EACH ROW EXECUTE FUNCTION app.seed_new_profile_scenario();
