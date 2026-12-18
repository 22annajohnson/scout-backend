ALTER TABLE app.singles_game
    ADD COLUMN replaces_game_id uuid,
    ADD FOREIGN KEY(match_id,replaces_game_id) REFERENCES app.singles_game(match_id,game_id),
    DROP CONSTRAINT singles_game_status_check,
    ADD CHECK(status IN ('pending','confirmed','declined','cancelled','rescheduled'));
CREATE UNIQUE INDEX one_pending_change ON app.singles_game(match_id,replaces_game_id)
    WHERE replaces_game_id IS NOT NULL AND status='pending';
GRANT INSERT(replaces_game_id) ON app.singles_game TO scout_app_runtime;

-- Either participant can cancel a future booking. Other transitions remain recipient-only.
CREATE POLICY game_cancel ON app.singles_game FOR UPDATE TO scout_app_runtime
    USING (app.can_message(match_id) AND status='confirmed' AND starts_at>clock_timestamp())
    WITH CHECK (app.can_message(match_id) AND status='cancelled');

-- Policies combine permissively. Check OLD and NEW together before any slot changes.
CREATE FUNCTION app.transition_game() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE actor uuid:=nullif(current_setting('scout.actor',true),'')::uuid;
BEGIN
    IF TG_OP='INSERT' THEN
        IF NEW.replaces_game_id IS NOT NULL THEN
            PERFORM FROM app.singles_game WHERE match_id=NEW.match_id AND game_id=NEW.replaces_game_id
                AND status='confirmed' AND starts_at>clock_timestamp() FOR UPDATE;
            IF NOT FOUND THEN RAISE EXCEPTION 'Closed game' USING ERRCODE='P1501'; END IF;
            UPDATE app.singles_game SET status='cancelled'
             WHERE match_id=NEW.match_id AND replaces_game_id=NEW.replaces_game_id
               AND status='pending' AND starts_at<=clock_timestamp();
        END IF;
        RETURN NEW;
    END IF;
    IF OLD.status='confirmed' AND NEW.status IN ('cancelled','rescheduled') THEN
        DELETE FROM app.game_slot WHERE match_id=OLD.match_id AND game_id=OLD.game_id;
        IF NEW.status='cancelled' THEN
            UPDATE app.singles_game SET status='cancelled'
             WHERE match_id=OLD.match_id AND replaces_game_id=OLD.game_id AND status='pending';
        END IF;
    ELSIF OLD.status='pending' AND NEW.status='cancelled' AND pg_trigger_depth()>1 THEN
        RETURN NEW;
    ELSIF OLD.status='pending' AND NEW.status IN ('confirmed','declined') AND OLD.proposer<>actor THEN
        IF NEW.status='confirmed' AND OLD.replaces_game_id IS NOT NULL THEN
            -- The existing AFTER trigger reserves both players. Any conflict rolls back this release.
            UPDATE app.singles_game SET status='rescheduled'
             WHERE match_id=OLD.match_id AND game_id=OLD.replaces_game_id
               AND status='confirmed' AND starts_at>clock_timestamp();
            IF NOT FOUND THEN RAISE EXCEPTION 'Closed game' USING ERRCODE='P1501'; END IF;
        END IF;
    ELSE
        RAISE EXCEPTION 'Closed game' USING ERRCODE='P1501';
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.transition_game() FROM PUBLIC;
CREATE TRIGGER transition_game BEFORE INSERT OR UPDATE OF status ON app.singles_game
    FOR EACH ROW EXECUTE FUNCTION app.transition_game();

CREATE FUNCTION app.game_free(thread uuid, start_time timestamptz, minutes integer, replacing uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
    SELECT NOT EXISTS (
        SELECT FROM app.game_slot s WHERE s.player IN (m.user_low,m.user_high)
        AND (replacing IS NULL OR (s.match_id,s.game_id)<>(thread,replacing))
        AND s.slot>=start_time AND s.slot<start_time + minutes * interval '1 minute'
    )
    FROM app.swipe_match m
    WHERE m.match_id=thread AND NULLIF(current_setting('scout.actor',true),'')::uuid IN (m.user_low,m.user_high)
      AND (replacing IS NULL OR EXISTS (SELECT FROM app.singles_game g
          WHERE g.match_id=thread AND g.game_id=replacing AND g.status='confirmed' AND g.starts_at>now()))
      AND minutes BETWEEN 30 AND 180 AND extract(second FROM start_time)=0
      AND start_time BETWEEN now() AND now()+interval '365 days'
      AND NOT EXISTS (SELECT FROM app.discovery_exclusion e
                      WHERE (e.actor_id,e.peer_id) IN ((m.user_low,m.user_high),(m.user_high,m.user_low)))
      AND (SELECT count(DISTINCT user_id) FROM app.swipe_profile p
           WHERE p.user_id IN (m.user_low,m.user_high) AND p.active AND p.published AND p.profile_data IS NOT NULL)=2
$$;
REVOKE ALL ON FUNCTION app.game_free(uuid,timestamptz,integer,uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.game_free(uuid,timestamptz,integer,uuid) TO scout_app_runtime;
CREATE OR REPLACE FUNCTION app.game_free(thread uuid,start_time timestamptz,minutes integer) RETURNS boolean
LANGUAGE sql STABLE SECURITY INVOKER SET search_path=pg_catalog AS $$
 SELECT app.game_free(thread,start_time,minutes,NULL::uuid)
$$;
