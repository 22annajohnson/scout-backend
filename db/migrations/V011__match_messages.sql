BEGIN;
-- A match is the thread. Invoker policies apply participant, peer visibility
-- and bidirectional block/unmatch checks even when opening an old thread.
CREATE FUNCTION app.can_message(thread uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY INVOKER SET search_path=pg_catalog AS $$
    SELECT app.profile_can_swipe() AND EXISTS (
        SELECT FROM app.swipe_match m
        JOIN app.swipe_profile peer ON peer.user_id = CASE
            WHEN m.user_low = NULLIF(current_setting('scout.actor',true),'')::uuid
            THEN m.user_high ELSE m.user_low END
        WHERE m.match_id = thread AND peer.profile_data IS NOT NULL
    )
$$;
REVOKE ALL ON FUNCTION app.can_message(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.can_message(uuid) TO scout_app_runtime;

CREATE TABLE app.match_message (
    match_id uuid NOT NULL REFERENCES app.swipe_match ON DELETE CASCADE,
    position bigint NOT NULL CHECK (position BETWEEN 1 AND 9007199254740991),
    sender_id uuid NOT NULL DEFAULT NULLIF(current_setting('scout.actor',true),'')::uuid,
    client_message_id uuid NOT NULL,
    body text NOT NULL CHECK (char_length(body) BETWEEN 1 AND 2000 AND body ~ '[^[:space:]]'),
    sent_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(match_id,position),
    UNIQUE(match_id,sender_id,client_message_id)
);
REVOKE ALL ON app.match_message FROM PUBLIC, scout_app_runtime;
ALTER TABLE app.match_message ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.match_message FORCE ROW LEVEL SECURITY;
GRANT SELECT, INSERT(match_id,position,client_message_id,body) ON app.match_message TO scout_app_runtime;
CREATE POLICY participant_history ON app.match_message FOR SELECT TO scout_app_runtime
    USING (app.can_message(match_id));
CREATE POLICY participant_send ON app.match_message FOR INSERT TO scout_app_runtime
    WITH CHECK (app.can_message(match_id) AND sender_id = NULLIF(current_setting('scout.actor',true),'')::uuid);

CREATE TABLE app.message_read_position (
    match_id uuid NOT NULL,
    reader_id uuid NOT NULL DEFAULT NULLIF(current_setting('scout.actor',true),'')::uuid,
    position bigint NOT NULL,
    PRIMARY KEY(match_id,reader_id),
    FOREIGN KEY(match_id,position) REFERENCES app.match_message ON DELETE CASCADE
);
REVOKE ALL ON app.message_read_position FROM PUBLIC, scout_app_runtime;
ALTER TABLE app.message_read_position ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.message_read_position FORCE ROW LEVEL SECURITY;
GRANT SELECT, INSERT(match_id,position), UPDATE(position) ON app.message_read_position TO scout_app_runtime;
CREATE POLICY own_message_position ON app.message_read_position TO scout_app_runtime
    USING (reader_id = NULLIF(current_setting('scout.actor',true),'')::uuid AND app.can_message(match_id));
COMMIT;
