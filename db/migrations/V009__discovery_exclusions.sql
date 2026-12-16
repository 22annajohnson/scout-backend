BEGIN;
-- Relationship writers record a directed block or unmatch. Either hides both sides.
CREATE TABLE app.discovery_exclusion (
    actor_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    peer_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    reason text NOT NULL CHECK (reason IN ('block','unmatch')),
    PRIMARY KEY (actor_id, peer_id, reason),
    CHECK (actor_id <> peer_id)
);
CREATE INDEX exclusion_peer ON app.discovery_exclusion(peer_id,actor_id);
REVOKE ALL ON app.discovery_exclusion FROM PUBLIC, scout_app_runtime;
ALTER TABLE app.discovery_exclusion ENABLE ROW LEVEL SECURITY;
-- Only the migration owner reads the underlying direction and reason.
CREATE FUNCTION app.discovery_allowed(peer uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = pg_catalog AS $$
    SELECT me IS NOT NULL AND NOT EXISTS (
        SELECT FROM app.discovery_exclusion e
        WHERE (e.actor_id = me AND e.peer_id = peer)
           OR (e.peer_id = me AND e.actor_id = peer)
    ) FROM (SELECT NULLIF(current_setting('scout.actor',true),'')::uuid AS me) viewer
$$;
REVOKE ALL ON FUNCTION app.discovery_allowed(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.discovery_allowed(uuid) TO scout_app_runtime;
-- Existing photo policy requires a visible profile, including on cache hits.
CREATE POLICY exclude_relationships ON app.swipe_profile AS RESTRICTIVE
    FOR SELECT TO scout_app_runtime USING (app.discovery_allowed(user_id));
COMMIT;
