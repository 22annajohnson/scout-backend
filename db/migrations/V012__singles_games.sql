-- The thread remains the authorization boundary. Only a recipient can resolve a proposal.
CREATE TABLE app.singles_game (
    match_id uuid NOT NULL REFERENCES app.swipe_match ON DELETE CASCADE,
    game_id uuid NOT NULL,
    proposer uuid NOT NULL DEFAULT NULLIF(current_setting('scout.actor', true),'')::uuid,
    starts_at timestamptz NOT NULL CHECK (isfinite(starts_at) AND extract(second FROM starts_at)=0),
    duration_minutes integer NOT NULL CHECK (duration_minutes BETWEEN 30 AND 180),
    court text NOT NULL CHECK (char_length(court) BETWEEN 1 AND 120 AND court ~ '[^[:space:]]'),
    status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','confirmed','declined')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (match_id, game_id),
    CHECK (starts_at > created_at AND starts_at <= created_at + interval '365 days')
);
CREATE INDEX game_thread ON app.singles_game(match_id,created_at DESC,game_id);
REVOKE ALL ON app.singles_game FROM PUBLIC, scout_app_runtime;
ALTER TABLE app.singles_game ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.singles_game FORCE ROW LEVEL SECURITY;
GRANT SELECT, INSERT(match_id,game_id,starts_at,duration_minutes,court), UPDATE(status)
    ON app.singles_game TO scout_app_runtime;
CREATE POLICY games_read ON app.singles_game FOR SELECT TO scout_app_runtime USING (app.can_message(match_id));
CREATE POLICY games_propose ON app.singles_game FOR INSERT TO scout_app_runtime
    WITH CHECK (app.can_message(match_id) AND proposer=current_setting('scout.actor')::uuid AND status='pending');
CREATE POLICY games_respond ON app.singles_game FOR UPDATE TO scout_app_runtime
    USING (app.can_message(match_id) AND proposer<>current_setting('scout.actor')::uuid
           AND status='pending' AND starts_at>clock_timestamp())
    WITH CHECK (app.can_message(match_id) AND status IN ('confirmed','declined'));

-- Half-open minute slots enforce cross-thread exclusion even on concurrent accepts.
-- Owner-only storage. No calendar entries are readable by the application role.
CREATE TABLE app.game_slot (
    player uuid NOT NULL,
    slot timestamptz NOT NULL,
    match_id uuid NOT NULL,
    game_id uuid NOT NULL,
    PRIMARY KEY(player,slot),
    FOREIGN KEY(match_id,game_id) REFERENCES app.singles_game ON DELETE CASCADE
);
REVOKE ALL ON app.game_slot FROM PUBLIC, scout_app_runtime;
ALTER TABLE app.game_slot ENABLE ROW LEVEL SECURITY;

CREATE FUNCTION app.reserve_singles_game() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
BEGIN
    INSERT INTO app.game_slot(player,slot,match_id,game_id)
    SELECT p.id,NEW.starts_at + n * interval '1 minute',NEW.match_id,NEW.game_id
    FROM app.swipe_match m CROSS JOIN LATERAL (VALUES(m.user_low),(m.user_high)) p(id)
    CROSS JOIN generate_series(0,NEW.duration_minutes-1) n
    WHERE m.match_id=NEW.match_id ORDER BY p.id,n;
    IF NOT FOUND THEN RAISE EXCEPTION 'Match required'; END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.reserve_singles_game() FROM PUBLIC,scout_app_runtime;
CREATE TRIGGER reserve_singles AFTER UPDATE OF status ON app.singles_game
    FOR EACH ROW WHEN (NEW.status='confirmed') EXECUTE FUNCTION app.reserve_singles_game();

-- Security definer bypasses ordinary visibility policies, so check both participants explicitly.
CREATE FUNCTION app.game_free(thread uuid, start_time timestamptz, minutes integer) RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog AS $$
    SELECT NOT EXISTS (
        SELECT FROM app.game_slot s WHERE s.player IN (m.user_low,m.user_high)
        AND s.slot>=start_time AND s.slot<start_time + minutes * interval '1 minute'
    )
    FROM app.swipe_match m
    WHERE m.match_id=thread AND NULLIF(current_setting('scout.actor',true),'')::uuid IN (m.user_low,m.user_high)
      AND minutes BETWEEN 30 AND 180 AND extract(second FROM start_time)=0
      AND start_time BETWEEN now() AND now()+interval '365 days'
      AND NOT EXISTS (SELECT FROM app.discovery_exclusion e
                      WHERE (e.actor_id,e.peer_id) IN ((m.user_low,m.user_high),(m.user_high,m.user_low)))
      AND (SELECT count(DISTINCT user_id) FROM app.swipe_profile p
           WHERE p.user_id IN (m.user_low,m.user_high) AND p.active AND p.published AND p.profile_data IS NOT NULL)=2
$$;
REVOKE ALL ON FUNCTION app.game_free(uuid,timestamptz,integer) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.game_free(uuid,timestamptz,integer) TO scout_app_runtime;
