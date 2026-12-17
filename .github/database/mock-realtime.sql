-- Local CI only. Capture transactional writes and simulate a channel authorization probe.
CREATE SCHEMA realtime;
CREATE TABLE realtime.messages(topic text, extension text, event text, payload jsonb, private boolean);
ALTER TABLE realtime.messages ENABLE ROW LEVEL SECURITY;
GRANT USAGE ON SCHEMA auth,realtime TO authenticated,anon;
GRANT SELECT,INSERT,UPDATE,DELETE ON realtime.messages TO authenticated,anon;
CREATE FUNCTION realtime.topic() RETURNS text LANGUAGE sql STABLE AS
$$ SELECT current_setting('test.topic',true) $$;
CREATE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE AS
$$ SELECT nullif(current_setting('test.uid',true),'')::uuid $$;
CREATE FUNCTION realtime.send(jsonb,text,text,boolean) RETURNS void LANGUAGE sql AS
$$ INSERT INTO realtime.messages VALUES ($3,'broadcast',$2,$1,$4) $$;
