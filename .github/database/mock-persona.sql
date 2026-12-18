-- Disposable CI database only. Stand in for V3 Auth and the private Helpers schema.
create role anon;
create role authenticated;
create role service_role;
create schema auth;
create table auth.users(id uuid primary key,raw_app_meta_data jsonb,email text,deleted_at timestamptz,email_confirmed_at timestamptz,banned_until timestamptz);
create schema scout_helpers;
create table scout_helpers.staff_access(user_id uuid, capability text);
create table scout_helpers.photos(id int primary key, jpeg bytea);
create table scout_helpers.staff_audit(actor uuid, operation text);
create function scout_helpers.match_days(input jsonb) returns jsonb language sql as $$
 select jsonb_agg(jsonb_build_object('day',i,'ranges',coalesce((
   select jsonb_agg(jsonb_build_object('startMinute',v->1,'endMinute',v->2,'endsNextDay',false))
   from jsonb_array_elements(input->'windows') v where (v->>0)::int=i
 ),'[]'::jsonb)) order by i) from generate_series(1,7) i
$$;

create table scout_helpers.test_accounts(user_id uuid primary key);
create table scout_helpers.players(key text primary key,actor uuid,candidate uuid,profile jsonb,live jsonb);
-- Publication fixture for the development wrapper. Real Persona also writes the profile.
create function scout_helpers.manage(payload jsonb) returns void language plpgsql as $$
begin
 if payload->>'op'='publish' then
   update scout_helpers.players set live=profile where key=payload->>'id';
   update app.development_seed_player set incoming_like=true
     where user_id=(select actor from scout_helpers.players where key=payload->>'id');
 end if;
end$$;
