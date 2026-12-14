BEGIN;
-- Promote only the actor's radius. Private edits and publication revision stay separate.
CREATE FUNCTION app.save_profile_radius(miles integer) RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE actor uuid := NULLIF(current_setting('scout.actor',true),'')::uuid;
BEGIN
    IF miles IS NULL OR miles NOT BETWEEN 1 AND 62 OR NOT app.profile_can_swipe() THEN
        RAISE EXCEPTION 'Invalid radius or unavailable profile';
    END IF;
    UPDATE app.player_profile_publication SET snapshot=jsonb_set(snapshot,'{location,radiusMiles}',to_jsonb(miles))
    WHERE user_id=actor;
    IF NOT FOUND THEN RAISE EXCEPTION 'Missing publication'; END IF;
    UPDATE app.swipe_profile SET profile_data=jsonb_set(profile_data,'{location,radiusMiles}',to_jsonb(miles))
    WHERE user_id=actor AND active AND published AND profile_data IS NOT NULL;
    IF NOT FOUND THEN RAISE EXCEPTION 'Missing profile'; END IF;
END $$;
REVOKE ALL ON FUNCTION app.save_profile_radius(integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.save_profile_radius(integer) TO scout_app_runtime;
COMMIT;
