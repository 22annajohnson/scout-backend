-- Explicit migration-owner operation after V005. Existing matches are backfilled quietly.
BEGIN;
CREATE TABLE app.match_event (
    event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    match_id uuid NOT NULL REFERENCES app.swipe_match(match_id),
    user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    peer_candidate_id uuid NOT NULL REFERENCES app.swipe_profile(candidate_id),
    delivery text NOT NULL CHECK(delivery IN ('earlier','completing','historical')),
    created_at timestamptz NOT NULL,
    banner_seen_at timestamptz,
    inbox_seen_at timestamptz,
    celebration_seen_at timestamptz,
    UNIQUE(match_id,user_id)
);
CREATE INDEX match_event_page ON app.match_event(user_id,created_at DESC,event_id DESC);
REVOKE ALL ON app.match_event FROM PUBLIC;
GRANT SELECT ON app.match_event TO scout_app_runtime;
GRANT UPDATE(banner_seen_at,inbox_seen_at,celebration_seen_at) ON app.match_event TO scout_app_runtime;
ALTER TABLE app.match_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.match_event FORCE ROW LEVEL SECURITY;
CREATE POLICY own_match_events ON app.match_event TO scout_app_runtime
    USING(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid)
    WITH CHECK(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid);

-- Only match insertion creates events. Runtime cannot manufacture events or edit delivery identity.
CREATE FUNCTION app.create_match_events() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE actor uuid := NULLIF(current_setting('scout.actor',true),'')::uuid;
BEGIN
    IF actor IS NULL OR actor NOT IN (NEW.user_low,NEW.user_high) THEN
        RAISE EXCEPTION 'Verified match participant required';
    END IF;
    INSERT INTO app.match_event(match_id,user_id,peer_candidate_id,delivery,created_at)
    SELECT NEW.match_id,recipient,p.candidate_id,
        CASE WHEN recipient=actor THEN 'completing' ELSE 'earlier' END,NEW.created_at
    FROM (VALUES(NEW.user_low,NEW.user_high),(NEW.user_high,NEW.user_low)) AS pair(recipient,peer)
    JOIN app.swipe_profile p ON p.user_id=pair.peer;
    IF NOT FOUND OR (SELECT count(*) FROM app.match_event WHERE match_id=NEW.match_id)<>2 THEN
        RAISE EXCEPTION 'Both match profiles required';
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.create_match_events() FROM PUBLIC,scout_app_runtime;
CREATE TRIGGER create_match_events AFTER INSERT ON app.swipe_match
    FOR EACH ROW EXECUTE FUNCTION app.create_match_events();

CREATE FUNCTION app.monotonic_match_ack() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
    IF (OLD.banner_seen_at IS NOT NULL AND NEW.banner_seen_at IS DISTINCT FROM OLD.banner_seen_at)
        OR (OLD.inbox_seen_at IS NOT NULL AND NEW.inbox_seen_at IS DISTINCT FROM OLD.inbox_seen_at)
        OR (OLD.celebration_seen_at IS NOT NULL AND NEW.celebration_seen_at IS DISTINCT FROM OLD.celebration_seen_at) THEN
        RAISE EXCEPTION 'Acknowledgments cannot be reversed';
    END IF;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.monotonic_match_ack() FROM PUBLIC,scout_app_runtime;
CREATE TRIGGER monotonic_match_ack BEFORE UPDATE ON app.match_event
    FOR EACH ROW EXECUTE FUNCTION app.monotonic_match_ack();

INSERT INTO app.match_event(match_id,user_id,peer_candidate_id,delivery,created_at,
    banner_seen_at,inbox_seen_at,celebration_seen_at)
SELECT m.match_id,pair.recipient,p.candidate_id,'historical',m.created_at,
    CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP
FROM app.swipe_match m
CROSS JOIN LATERAL (VALUES(m.user_low,m.user_high),(m.user_high,m.user_low)) pair(recipient,peer)
JOIN app.swipe_profile p ON p.user_id=pair.peer;
COMMIT;
