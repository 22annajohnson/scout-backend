-- Explicit development rollout approval required. No automatic startup migration.
-- Existing private onboarding data is NOT published or modified by this migration.
BEGIN;
CREATE TABLE app.player_profile_draft (
    user_id uuid PRIMARY KEY REFERENCES app.starter_profile(user_id),
    revision bigint NOT NULL CHECK (revision BETWEEN 1 AND 9007199254740991),
    draft jsonb NOT NULL CHECK (jsonb_typeof(draft)='object'),
    resume_section text NOT NULL CHECK (resume_section IN ('overview','basics','photosBio','game','location','availability')),
    updated_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE app.player_profile_photo (
    photo_id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    jpeg bytea NOT NULL CHECK (octet_length(jpeg) BETWEEN 1 AND 2097152)
);
CREATE TABLE app.player_profile_publication (
    user_id uuid PRIMARY KEY REFERENCES app.starter_profile(user_id),
    candidate_id uuid NOT NULL UNIQUE REFERENCES app.swipe_profile(candidate_id),
    revision bigint NOT NULL,
    snapshot jsonb NOT NULL,
    published_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE app.player_profile_submission (
    user_id uuid NOT NULL REFERENCES app.starter_profile(user_id),
    idempotency_key uuid NOT NULL,
    request_sha256 char(64) NOT NULL,
    result_json jsonb NOT NULL,
    PRIMARY KEY (user_id,idempotency_key)
);
ALTER TABLE app.swipe_profile ADD COLUMN profile_data jsonb;
REVOKE ALL ON app.player_profile_draft,app.player_profile_photo,app.player_profile_publication,app.player_profile_submission FROM PUBLIC;
GRANT SELECT,INSERT,UPDATE ON app.player_profile_draft TO scout_app_runtime;
GRANT SELECT,INSERT,DELETE ON app.player_profile_photo TO scout_app_runtime;
GRANT SELECT ON app.player_profile_publication TO scout_app_runtime;
GRANT SELECT,INSERT ON app.player_profile_submission TO scout_app_runtime;
ALTER TABLE app.player_profile_draft ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_draft FORCE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_photo ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_photo FORCE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_publication ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_publication FORCE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_submission ENABLE ROW LEVEL SECURITY;
ALTER TABLE app.player_profile_submission FORCE ROW LEVEL SECURITY;
CREATE POLICY own_profile_draft ON app.player_profile_draft TO scout_app_runtime
 USING(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid) WITH CHECK(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid);
CREATE POLICY own_profile_photo ON app.player_profile_photo TO scout_app_runtime
 USING(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid) WITH CHECK(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid);
CREATE POLICY own_profile_publication ON app.player_profile_publication FOR SELECT TO scout_app_runtime
 USING(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid);
CREATE POLICY own_profile_submission ON app.player_profile_submission TO scout_app_runtime
 USING(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid) WITH CHECK(user_id=NULLIF(current_setting('scout.actor',true),'')::uuid);

-- The runtime cannot directly write discovery projections or choose a development marker.
-- This narrow owner function publishes only its transaction's actor and an owned validated draft.
CREATE FUNCTION app.publish_player_profile() RETURNS uuid
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,app AS $$
DECLARE actor uuid:=NULLIF(current_setting('scout.actor',true),'')::uuid;
 data jsonb; draft_revision bigint; candidate uuid; photo uuid; bytes bytea; position integer:=0; day_count integer;
BEGIN
 IF actor IS NULL THEN RAISE EXCEPTION 'Verified actor required'; END IF;
 SELECT draft,revision INTO data,draft_revision FROM app.player_profile_draft WHERE user_id=actor FOR UPDATE;
 IF data IS NULL OR jsonb_typeof(data) IS DISTINCT FROM 'object'
 OR data-ARRAY['firstName','age','sportId','photoIds','bio','skill','intensity','intents','location','availability'] <> '{}'::jsonb
 OR jsonb_typeof(data->'firstName') IS DISTINCT FROM 'string'
 OR jsonb_typeof(data->'age') IS DISTINCT FROM 'number'
 OR jsonb_typeof(data->'sportId') IS DISTINCT FROM 'string'
 OR jsonb_typeof(data->'bio') IS DISTINCT FROM 'string'
 OR jsonb_typeof(data->'skill') IS DISTINCT FROM 'string'
 OR jsonb_typeof(data->'intensity') IS DISTINCT FROM 'string'
 OR jsonb_typeof(data->'intents') IS DISTINCT FROM 'array'
 OR jsonb_typeof(data->'photoIds') IS DISTINCT FROM 'array'
 OR jsonb_typeof(data->'location') IS DISTINCT FROM 'object'
 OR jsonb_typeof(data#>'{location,latitude}') IS DISTINCT FROM 'number'
 OR jsonb_typeof(data#>'{location,longitude}') IS DISTINCT FROM 'number'
 OR jsonb_typeof(data#>'{location,radiusMiles}') IS DISTINCT FROM 'number'
 OR (data->'location')-ARRAY['latitude','longitude','radiusMiles'] <> '{}'::jsonb
 OR jsonb_typeof(data->'availability') IS DISTINCT FROM 'object'
 OR jsonb_typeof(data#>'{availability,timeZone}') IS DISTINCT FROM 'string'
 OR jsonb_typeof(data#>'{availability,days}') IS DISTINCT FROM 'array'
 OR (data->'availability')-ARRAY['timeZone','days'] <> '{}'::jsonb
 THEN RAISE EXCEPTION 'Typed profile fields required'; END IF;
 IF (data#>>'{location,latitude}')::numeric <> round((data#>>'{location,latitude}')::numeric,2)
 OR (data#>>'{location,longitude}')::numeric <> round((data#>>'{location,longitude}')::numeric,2)
 THEN RAISE EXCEPTION 'Coarse location required'; END IF;
 IF EXISTS(SELECT 1 FROM jsonb_array_elements(data#>'{availability,days}') WITH ORDINALITY AS item(d,ordinal)
   WHERE jsonb_typeof(d) IS DISTINCT FROM 'object' OR jsonb_typeof(d->'day') IS DISTINCT FROM 'number'
   OR jsonb_typeof(d->'ranges') IS DISTINCT FROM 'array' OR d-ARRAY['day','ranges'] <> '{}'::jsonb
   OR (d->>'day')::integer<>ordinal)
 THEN RAISE EXCEPTION 'Canonical days required'; END IF;
 IF EXISTS(SELECT 1 FROM jsonb_array_elements(data#>'{availability,days}') d,jsonb_array_elements(d->'ranges') r
   WHERE jsonb_typeof(r) IS DISTINCT FROM 'object' OR r-ARRAY['startMinute','endMinute','endsNextDay'] <> '{}'::jsonb
   OR jsonb_typeof(r->'startMinute') IS DISTINCT FROM 'number' OR jsonb_typeof(r->'endMinute') IS DISTINCT FROM 'number'
   OR jsonb_typeof(r->'endsNextDay') IS DISTINCT FROM 'boolean')
 THEN RAISE EXCEPTION 'Typed time ranges required'; END IF;
 IF EXISTS(SELECT 1 FROM jsonb_array_elements(data#>'{availability,days}') d CROSS JOIN LATERAL (
   SELECT (r->>'startMinute')::integer start_minute,
     lag((r->>'endMinute')::integer) OVER(ORDER BY ordinal) previous_end
   FROM jsonb_array_elements(d->'ranges') WITH ORDINALITY AS item(r,ordinal)
 ) ranges WHERE previous_end>=start_minute)
 THEN RAISE EXCEPTION 'Canonical merged ranges required'; END IF;
 IF data IS NULL OR NOT EXISTS(SELECT 1 FROM app.onboarding_draft WHERE user_id=actor AND completed_at IS NOT NULL)
   OR COALESCE(length(btrim(data->>'firstName')),0) NOT BETWEEN 1 AND 80
   OR COALESCE((data->>'age')::integer,0) NOT BETWEEN 18 AND 150
   OR data->>'sportId' IS DISTINCT FROM 'pickleball'
   OR COALESCE(length(btrim(data->>'bio')),0) NOT BETWEEN 1 AND 200
   OR COALESCE(data->>'skill','') NOT IN ('justStarting','gettingComfortable','confident')
   OR COALESCE(data->>'intensity','') NOT IN ('goodCompany','challenge')
   OR COALESCE(jsonb_array_length(data->'intents'),0) NOT BETWEEN 1 AND 4
   OR COALESCE(jsonb_array_length(data->'photoIds'),0) NOT BETWEEN 1 AND 3
   OR COALESCE((data#>>'{location,radiusMiles}')::integer,0) NOT BETWEEN 1 AND 62
   OR data#>>'{location,latitude}' IS NULL OR (data#>>'{location,latitude}')::numeric NOT BETWEEN -90 AND 90
   OR data#>>'{location,longitude}' IS NULL OR (data#>>'{location,longitude}')::numeric NOT BETWEEN -180 AND 180
   OR NOT EXISTS(SELECT 1 FROM pg_timezone_names WHERE name=data#>>'{availability,timeZone}')
 THEN RAISE EXCEPTION 'Complete profile required'; END IF;
 IF EXISTS(SELECT 1 FROM jsonb_array_elements_text(data->'intents') v WHERE v NOT IN ('regularPartner','pickupGames','learnTogether','tournaments'))
 OR (SELECT count(DISTINCT v) FROM jsonb_array_elements_text(data->'intents') v)<>jsonb_array_length(data->'intents')
 OR (SELECT count(DISTINCT v) FROM jsonb_array_elements_text(data->'photoIds') v)<>jsonb_array_length(data->'photoIds')
 THEN RAISE EXCEPTION 'Invalid profile selection'; END IF;
 SELECT count(DISTINCT (d->>'day')::integer) INTO day_count FROM jsonb_array_elements(data#>'{availability,days}') d;
 IF day_count<>7 OR jsonb_array_length(data#>'{availability,days}')<>7
 OR NOT EXISTS(SELECT 1 FROM jsonb_array_elements(data#>'{availability,days}') d,jsonb_array_elements(d->'ranges') r)
 OR EXISTS(SELECT 1 FROM jsonb_array_elements(data#>'{availability,days}') d WHERE (d->>'day')::integer NOT BETWEEN 1 AND 7 OR jsonb_array_length(d->'ranges')>8)
 OR EXISTS(SELECT 1 FROM jsonb_array_elements(data#>'{availability,days}') d,jsonb_array_elements(d->'ranges') r
    WHERE (r->>'startMinute')::integer NOT BETWEEN 0 AND 1425 OR (r->>'endMinute')::integer NOT BETWEEN 1 AND 1440
      OR (r->>'startMinute')::integer%15<>0 OR (r->>'endMinute')::integer%15<>0
      OR (r->>'endMinute')::integer<=(r->>'startMinute')::integer OR (r->>'endsNextDay')::boolean)
 THEN RAISE EXCEPTION 'Valid weekly availability required'; END IF;
 SELECT candidate_id INTO candidate FROM app.swipe_profile WHERE user_id=actor;
 IF candidate IS NULL THEN candidate:=gen_random_uuid(); END IF;
 INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,introduction,sport_id,published,profile_data)
 VALUES(candidate,actor,data->>'firstName',(data->>'age')::integer,data->>'bio',data->>'sportId',true,data)
 ON CONFLICT(user_id) DO UPDATE SET name=EXCLUDED.name,age=EXCLUDED.age,introduction=EXCLUDED.introduction,sport_id=EXCLUDED.sport_id,published=true,profile_data=EXCLUDED.profile_data;
 DELETE FROM app.swipe_photo WHERE candidate_id=candidate;
 FOR photo IN SELECT value::uuid FROM jsonb_array_elements_text(data->'photoIds') LOOP
   SELECT jpeg INTO bytes FROM app.player_profile_photo WHERE user_id=actor AND photo_id=photo;
   IF bytes IS NULL THEN SELECT jpeg INTO bytes FROM app.onboarding_photo WHERE user_id=actor AND photo_id=photo; END IF;
   IF bytes IS NULL THEN RAISE EXCEPTION 'Owned photo required'; END IF;
   INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg)
     VALUES(candidate,photo,position,(data->>'firstName')||' profile photo '||(position+1),bytes);
   position:=position+1;
 END LOOP;
 INSERT INTO app.player_profile_publication(user_id,candidate_id,revision,snapshot) VALUES(actor,candidate,draft_revision,data)
 ON CONFLICT(user_id) DO UPDATE SET revision=EXCLUDED.revision,snapshot=EXCLUDED.snapshot,published_at=CURRENT_TIMESTAMP;
 RETURN candidate;
END $$;
REVOKE ALL ON FUNCTION app.publish_player_profile() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.publish_player_profile() TO scout_app_runtime;
CREATE FUNCTION app.profile_can_swipe() RETURNS boolean LANGUAGE sql STABLE SECURITY DEFINER SET search_path=pg_catalog,app AS $$
 SELECT EXISTS(SELECT 1 FROM app.player_profile_publication b JOIN app.swipe_profile p USING(candidate_id)
 WHERE b.user_id=NULLIF(current_setting('scout.actor',true),'')::uuid AND p.published AND p.active AND p.profile_data IS NOT NULL)
$$;
REVOKE ALL ON FUNCTION app.profile_can_swipe() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.profile_can_swipe() TO scout_app_runtime;
COMMIT;
