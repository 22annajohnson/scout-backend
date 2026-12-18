-- Development only. Both the staff RPC and local bridge call manage once per
-- published player, including every member of a bulk publication.
do $$begin
 if to_regprocedure('scout_helpers.manage_player(jsonb)') is null then
   alter function scout_helpers.manage(jsonb) rename to manage_player;
 end if;
end$$;
revoke all on function scout_helpers.manage_player(jsonb) from public,anon,authenticated;

create or replace function scout_helpers.manage(payload jsonb) returns void
language plpgsql set search_path=pg_catalog,pg_temp as $$
declare
 sender uuid;
 card uuid;
 recipient uuid;
begin
 perform scout_helpers.manage_player(payload);
 if payload->>'op' is distinct from 'publish' then return; end if;

 select h.actor,h.candidate into sender,card
 from scout_helpers.players h
 join app.development_seed_player d on (d.user_id,d.candidate_id)=(h.actor,h.candidate)
 where h.key=payload->>'id' and h.live=h.profile and d.incoming_like
   and h.live->>'scenario'='Incoming like';
 if not found then
   if payload ? 'likeTarget' then raise invalid_parameter_value; end if;
   return;
 end if;

 if payload ? 'likeTarget' then
   recipient := (payload->>'likeTarget')::uuid;
   if recipient is null then raise invalid_parameter_value; end if;
   -- The first-publication trigger must not send a targeted like to future players.
   update app.development_seed_player set incoming_like=false where user_id=sender;
 end if;

 with eligible as (
   select v.user_id,v.candidate_id
   from app.swipe_profile v
   join auth.users u on u.id=v.user_id
   join app.player_profile_publication b using(user_id,candidate_id)
   join app.swipe_profile s on s.candidate_id=card and s.user_id=sender and s.sport_id=v.sport_id
   where (recipient is null or recipient=v.user_id)
     and v.active and v.published and v.user_id<>sender
     and s.active and s.published and s.development_profile
     and u.deleted_at is null and u.email_confirmed_at is not null
     and (u.banned_until is null or u.banned_until<=now())
     and ((not v.development_profile and exists(select from scout_helpers.test_accounts a where a.user_id=v.user_id))
       or exists(select from scout_helpers.demo_pairs p join app.swipe_match m using(match_id)
         where v.user_id in (m.user_low,m.user_high) and u.raw_app_meta_data->>'scout_demo'=p.pair_id::text))
     and exists(select from app.swipe_photo f where f.candidate_id=s.candidate_id)
     and s.profile_data#>>'{location,latitude}' is not null
     and s.profile_data#>>'{location,longitude}' is not null
     and v.profile_data#>>'{location,latitude}' is not null
     and v.profile_data#>>'{location,longitude}' is not null
     and 3958.7613*2*asin(sqrt(least(1.0,greatest(0.0,
       power(sin(radians((s.profile_data#>>'{location,latitude}')::float-(v.profile_data#>>'{location,latitude}')::float)/2),2)
       +cos(radians((v.profile_data#>>'{location,latitude}')::float))*cos(radians((s.profile_data#>>'{location,latitude}')::float))
       *power(sin(radians((s.profile_data#>>'{location,longitude}')::float-(v.profile_data#>>'{location,longitude}')::float)/2),2)
     )))) <= (v.profile_data#>>'{location,radiusMiles}')::int
     and not exists(select from app.discovery_exclusion e where
       (e.actor_id,e.peer_id) in ((sender,v.user_id),(v.user_id,sender)))
     and not exists(select from app.swipe_action a where
       (a.user_id,a.candidate_id) in ((sender,v.candidate_id),(v.user_id,card)))
     and not exists(select from app.swipe_like l where
       (l.sender_user_id,l.recipient_user_id) in ((sender,v.user_id),(v.user_id,sender)))
     and not exists(select from app.swipe_match m where m.user_low=least(sender,v.user_id) and m.user_high=greatest(sender,v.user_id))
 ), actions as (
   insert into app.swipe_action(user_id,candidate_id,decision)
   select sender,candidate_id,'like' from eligible order by candidate_id
   on conflict do nothing returning candidate_id
 )
 insert into app.swipe_like(sender_user_id,recipient_user_id,candidate_id)
 select sender,e.user_id,e.candidate_id from eligible e join actions using(candidate_id)
 on conflict do nothing;
 if recipient is not null and not found then
   raise invalid_parameter_value using message='Selected account is not eligible for a new like';
 end if;
end$$;
revoke all on function scout_helpers.manage(jsonb) from public,anon,authenticated;
