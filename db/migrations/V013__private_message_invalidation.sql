-- Only private channels. Do not grant table access or rely on permissive policies alone.
DO $$
BEGIN
    IF NOT (SELECT relrowsecurity FROM pg_class WHERE oid='realtime.messages'::regclass)
       OR to_regprocedure('realtime.send(jsonb,text,text,boolean)') IS NULL THEN
        RAISE EXCEPTION 'Supabase Realtime with RLS and broadcast support required';
    END IF;
END $$;

CREATE POLICY scout_inbox_receive ON realtime.messages FOR SELECT TO authenticated
    USING (extension='broadcast' AND topic=(SELECT realtime.topic())
           AND topic='scout:messages:'||(SELECT auth.uid())::text);

-- Existing broad grants for other features cannot open this namespace.
CREATE POLICY scout_inbox_isolation ON realtime.messages AS RESTRICTIVE FOR SELECT TO anon,authenticated
    USING ((topic NOT LIKE 'scout:messages:%' AND coalesce((SELECT realtime.topic()),'') NOT LIKE 'scout:messages:%')
        OR (current_user='authenticated' AND extension='broadcast' AND topic=(SELECT realtime.topic())
            AND topic='scout:messages:'||(SELECT auth.uid())::text));
CREATE POLICY scout_inbox_receive_only ON realtime.messages AS RESTRICTIVE FOR INSERT TO anon,authenticated
    WITH CHECK (topic NOT LIKE 'scout:messages:%' AND coalesce((SELECT realtime.topic()),'') NOT LIKE 'scout:messages:%');

CREATE POLICY scout_inbox_no_edit ON realtime.messages AS RESTRICTIVE FOR UPDATE TO anon,authenticated
    USING (topic NOT LIKE 'scout:messages:%') WITH CHECK (topic NOT LIKE 'scout:messages:%');
CREATE POLICY scout_inbox_no_delete ON realtime.messages AS RESTRICTIVE FOR DELETE TO anon,authenticated
    USING (topic NOT LIKE 'scout:messages:%');

-- Broadcast writes participate in the message transaction. A transport failure must
-- not lose a message; clients also refresh through the authorized BFF on resume.
CREATE FUNCTION app.invalidate_message_inbox() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE recipient uuid;
BEGIN
    IF TG_TABLE_NAME='match_message' THEN
        FOR recipient IN SELECT unnest(ARRAY[user_low,user_high]) FROM app.swipe_match WHERE match_id=NEW.match_id LOOP
            PERFORM realtime.send('{"version":1}'::jsonb,'messages_changed','scout:messages:'||recipient::text,true);
        END LOOP;
    ELSIF TG_OP='INSERT' OR NEW.position>OLD.position THEN
        PERFORM realtime.send('{"version":1}'::jsonb,'messages_changed','scout:messages:'||NEW.reader_id::text,true);
    END IF;
    RETURN NEW;
EXCEPTION WHEN OTHERS THEN
    RAISE WARNING 'Scout inbox invalidation failed (%)', SQLSTATE;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.invalidate_message_inbox() FROM PUBLIC,anon,authenticated,scout_app_runtime;
CREATE TRIGGER scout_message_insert AFTER INSERT ON app.match_message
    FOR EACH ROW EXECUTE FUNCTION app.invalidate_message_inbox();
CREATE TRIGGER scout_message_read AFTER INSERT OR UPDATE OF position ON app.message_read_position
    FOR EACH ROW EXECUTE FUNCTION app.invalidate_message_inbox();
