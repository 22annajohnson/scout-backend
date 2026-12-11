-- Explicit migration-owner operation. No runtime migration or automatic profile publication.
BEGIN;
-- Composite keys bind each incoming like to a real like action and its actual recipient.
ALTER TABLE app.swipe_action ADD UNIQUE (user_id, candidate_id, decision);
ALTER TABLE app.swipe_profile ADD UNIQUE (candidate_id, user_id);
CREATE TABLE app.swipe_like (
    sender_user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    recipient_user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    candidate_id uuid NOT NULL,
    decision text NOT NULL DEFAULT 'like' CHECK (decision = 'like'),
    PRIMARY KEY (sender_user_id, recipient_user_id),
    CHECK (sender_user_id <> recipient_user_id),
    FOREIGN KEY (sender_user_id, candidate_id, decision)
        REFERENCES app.swipe_action(user_id, candidate_id, decision),
    FOREIGN KEY (candidate_id, recipient_user_id)
        REFERENCES app.swipe_profile(candidate_id, user_id)
);
-- Backfill existing likes without exposing passes or changing saved decisions.
INSERT INTO app.swipe_like(sender_user_id, recipient_user_id, candidate_id)
SELECT a.user_id, p.user_id, a.candidate_id
FROM app.swipe_action a JOIN app.swipe_profile p USING(candidate_id)
WHERE a.decision = 'like' AND a.user_id <> p.user_id;

CREATE TABLE app.swipe_match (
    match_id uuid PRIMARY KEY,
    user_low uuid NOT NULL REFERENCES app.starter_profile(user_id),
    user_high uuid NOT NULL REFERENCES app.starter_profile(user_id),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (user_low, user_high),
    CHECK (user_low < user_high)
);
ALTER TABLE app.swipe_submission ADD COLUMN match_status text NOT NULL DEFAULT 'none'
    CHECK (match_status IN ('matched', 'none'));
ALTER TABLE app.swipe_submission ADD COLUMN match_id uuid REFERENCES app.swipe_match(match_id);
ALTER TABLE app.swipe_submission ADD CHECK ((match_status = 'matched') = (match_id IS NOT NULL));

REVOKE ALL ON app.swipe_like, app.swipe_match FROM PUBLIC;
GRANT SELECT, INSERT ON app.swipe_like, app.swipe_match TO scout_app_runtime;
ALTER TABLE app.swipe_like ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_like FORCE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_match ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.swipe_match FORCE ROW LEVEL SECURITY;
CREATE POLICY participant_likes ON app.swipe_like FOR SELECT TO scout_app_runtime
    USING (NULLIF(current_setting('scout.actor', true),'')::uuid IN (sender_user_id, recipient_user_id));
CREATE POLICY own_like_insert ON app.swipe_like FOR INSERT TO scout_app_runtime
    WITH CHECK (sender_user_id = NULLIF(current_setting('scout.actor', true),'')::uuid);
CREATE POLICY participant_matches ON app.swipe_match FOR SELECT TO scout_app_runtime
    USING (NULLIF(current_setting('scout.actor', true),'')::uuid IN (user_low, user_high));
CREATE POLICY mutual_match_insert ON app.swipe_match FOR INSERT TO scout_app_runtime
    WITH CHECK (NULLIF(current_setting('scout.actor', true),'')::uuid IN (user_low, user_high)
        AND EXISTS (SELECT 1 FROM app.swipe_like l WHERE l.sender_user_id=user_low AND l.recipient_user_id=user_high)
        AND EXISTS (SELECT 1 FROM app.swipe_like l WHERE l.sender_user_id=user_high AND l.recipient_user_id=user_low));
COMMIT;
