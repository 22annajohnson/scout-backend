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
