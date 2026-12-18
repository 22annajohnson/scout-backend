ALTER TABLE app.singles_game ADD COLUMN responded_at timestamptz;
CREATE FUNCTION app.timestamp_game_response() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog AS $$
BEGIN
    NEW.responded_at := clock_timestamp();
    RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION app.timestamp_game_response() FROM PUBLIC;
CREATE TRIGGER game_response_time BEFORE UPDATE OF status ON app.singles_game
    FOR EACH ROW WHEN (OLD.status IS DISTINCT FROM NEW.status)
    EXECUTE FUNCTION app.timestamp_game_response();

-- Same private invalidation as a new text. No game data travels over the channel.
CREATE FUNCTION app.invalidate_game_inbox() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog AS $$
DECLARE recipient uuid;
BEGIN
    FOR recipient IN SELECT unnest(ARRAY[user_low,user_high]) FROM app.swipe_match WHERE match_id=NEW.match_id LOOP
        PERFORM realtime.send('{"version":1}'::jsonb,'messages_changed','scout:messages:'||recipient::text,true);
    END LOOP;
    RETURN NEW;
EXCEPTION WHEN OTHERS THEN
    RAISE WARNING 'Scout game invalidation failed (%)', SQLSTATE;
    RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION app.invalidate_game_inbox() FROM PUBLIC;
CREATE TRIGGER game_inbox_changed AFTER INSERT OR UPDATE OF status ON app.singles_game
    FOR EACH ROW EXECUTE FUNCTION app.invalidate_game_inbox();
