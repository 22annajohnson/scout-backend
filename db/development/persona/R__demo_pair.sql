-- Persona Studio, development V3 only. Install after the staff API.
create table if not exists scout_helpers.demo_pairs (
 owner_id uuid primary key references auth.users(id),
 pair_id uuid unique not null default gen_random_uuid(),
 match_id uuid unique references app.swipe_match(match_id)
);
alter table scout_helpers.demo_pairs enable row level security;
revoke all on scout_helpers.demo_pairs from public,anon,authenticated;

-- Only the Edge Function supplies the verified staff identity. Never accept
-- target IDs from the browser. Auth creation is resumable between calls.
create or replace function public.scout_demo_pair(operator_id uuid, finish boolean)
returns jsonb language plpgsql security definer set search_path=pg_catalog,pg_temp as $$
declare
 pair scout_helpers.demo_pairs;
 ids uuid[] := '{}'; cards uuid[] := '{}'; accounts jsonb := '[]';
 label text; address text; uid uuid; photo uuid; data jsonb; i int;
begin
 if not exists(select from scout_helpers.staff_access s join auth.users u on u.id=s.user_id
    where s.user_id=operator_id and s.capability='persona' and u.deleted_at is null
      and u.email_confirmed_at is not null and (u.banned_until is null or u.banned_until<=now()))
 then raise insufficient_privilege; end if;
 insert into scout_helpers.demo_pairs(owner_id) values(operator_id) on conflict do nothing;
 select * into strict pair from scout_helpers.demo_pairs where owner_id=operator_id for update;
 for i in 1..2 loop
   label := (array['Demo Alex','Demo Riley'])[i];
   address := 'scout-'||pair.pair_id||'-'||i||'@example.com';
   select id into uid from auth.users where email=address and deleted_at is null
     and email_confirmed_at is not null and raw_app_meta_data->>'scout_demo'=pair.pair_id::text;
   accounts := accounts || jsonb_build_object('name',label,'email',address,'created',uid is not null);
   if pair.match_id is not null and uid is null then raise exception 'Missing demo identity'; end if;
   if not finish or pair.match_id is not null then continue; end if;
   if uid is null then raise exception 'Both demo identities required'; end if;
   ids[i] := uid;
   insert into app.onboarding_draft(user_id,revision,current_step,reached_step,first_name,age,sport_id,completed_at,location_status,photo_status)
     values(uid,1,5,5,label,27+i,'pickleball',now(),'skipped','skipped');
   insert into app.starter_profile(user_id,first_name,age,sport_id,latitude,longitude)
     values(uid,label,27+i,'pickleball',43.54,-70.85);
   insert into app.player_profile_photo(photo_id,user_id,jpeg)
     select gen_random_uuid(),uid,jpeg from scout_helpers.photos order by id offset (i-1) limit 1
     returning photo_id into strict photo;
   data := jsonb_build_object('firstName',label,'age',27+i,'sportId','pickleball',
     'photoIds',jsonb_build_array(photo),'bio','Shapleigh · Weeknight pickleball',
     'skill','gettingComfortable','intensity','goodCompany','intents',jsonb_build_array('regularPartner'),
     'location',jsonb_build_object('latitude',43.54,'longitude',-70.85,'radiusMiles',16),
     'availability',jsonb_build_object('timeZone','America/New_York',
       'days',scout_helpers.match_days('{"time":"Custom","windows":[[2,1080,1200],[4,1080,1200]]}')));
   insert into app.player_profile_draft(user_id,revision,draft,resume_section) values(uid,1,data,'overview');
   insert into app.swipe_profile(candidate_id,user_id,name,age,sport_id,development_profile)
     values(gen_random_uuid(),uid,label,27+i,'pickleball',true);
   perform set_config('scout.actor',uid::text,true);
   cards[i] := app.publish_player_profile();
 end loop;
 if finish and pair.match_id is null then
   for i in 1..2 loop
     insert into app.swipe_action(user_id,candidate_id,decision) values(ids[i],cards[3-i],'like');
     insert into app.swipe_like(sender_user_id,recipient_user_id,candidate_id) values(ids[i],ids[3-i],cards[3-i]);
   end loop;
   insert into app.swipe_match(match_id,user_low,user_high)
     values(gen_random_uuid(),least(ids[1],ids[2]),greatest(ids[1],ids[2])) returning match_id into pair.match_id;
   perform set_config('scout.actor','',true);
   update scout_helpers.demo_pairs set match_id=pair.match_id where owner_id=operator_id;
   insert into scout_helpers.staff_audit(actor,operation) values(operator_id,'demoPair');
 end if;
 return jsonb_build_object('pair',pair.pair_id,'accounts',accounts,'ready',pair.match_id is not null);
end $$;
revoke all on function public.scout_demo_pair(uuid,boolean) from public,anon,authenticated;
grant execute on function public.scout_demo_pair(uuid,boolean) to service_role;

-- Demo profiles supply photos and coordinates separately from onboarding.
-- Repair only the original completed drafts for verified members of a demo pair.
update app.onboarding_draft d
set location_status='skipped', photo_status='skipped'
from scout_helpers.demo_pairs p
join app.swipe_match m on m.match_id=p.match_id
join auth.users u on u.id in (m.user_low,m.user_high)
where d.user_id=u.id and u.deleted_at is null
  and u.raw_app_meta_data->>'scout_demo'=p.pair_id::text
  and u.email in ('scout-'||p.pair_id||'-1@example.com','scout-'||p.pair_id||'-2@example.com')
  and d.revision=1 and d.completed_at is not null and d.current_step=5 and d.reached_step=5
  and d.location_status='unset' and d.photo_status='unset'
  and d.latitude is null and d.longitude is null and d.photo_id is null;
