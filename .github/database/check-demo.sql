begin;
do $$
declare op uuid:=gen_random_uuid(); r jsonb; item jsonb;
begin
 if has_function_privilege('authenticated','public.scout_demo_pair(uuid,boolean)','execute')
   or has_function_privilege('anon','public.scout_demo_pair(uuid,boolean)','execute')
 then raise exception 'Public demo access'; end if;
 insert into auth.users(id,email_confirmed_at) values(op,now());
 begin
   perform public.scout_demo_pair(op,false);
   raise exception 'Nonstaff access';
 exception when insufficient_privilege then null; end;
 insert into scout_helpers.staff_access values(op,'persona');
 insert into scout_helpers.photos values(1,decode('ffd8ffd9','hex')),(2,decode('ffd8ffd9','hex'));
 r:=public.scout_demo_pair(op,false);
 for item in select value from jsonb_array_elements(r->'accounts') loop
   insert into auth.users(id,email,email_confirmed_at,raw_app_meta_data)
    values(gen_random_uuid(),item->>'email',now(),jsonb_build_object('scout_demo',r->>'pair'));
 end loop;
 perform public.scout_demo_pair(op,true);
 r:=public.scout_demo_pair(op,true);
 if (select count(*) from app.onboarding_draft d join auth.users u on u.id=d.user_id
     where u.raw_app_meta_data->>'scout_demo'=r->>'pair' and d.completed_at is not null
       and d.location_status='skipped' and d.photo_status='skipped')<>2
 then raise exception 'Incomplete demo onboarding'; end if;
 if r->>'ready' is distinct from 'true' or (select count(*) from app.match_event)<>2
   or (select count(*) from app.player_profile_publication)<>2
   or (select count(*) from app.swipe_like)<>2 then raise exception 'Invalid pair'; end if;
end$$;
-- Isolate this scenario from the message tests below.
savepoint incoming_likes;
do $$
declare seed uuid:=gen_random_uuid(); card uuid:=gen_random_uuid(); a uuid; b uuid;
 cmd jsonb:='{"op":"publish","id":"seed"}';
begin
 select user_low,user_high into strict a,b from app.swipe_match;
 insert into app.starter_profile(user_id,first_name,age,sport_id) values(seed,'Test',24,'pickleball');
 insert into app.swipe_profile(candidate_id,user_id,name,age,sport_id,development_profile,published,profile_data)
 select card,seed,'Seed',24,'pickleball',true,true,profile_data from app.swipe_profile where user_id=a;
 insert into app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg)
 values(card,gen_random_uuid(),0,'Test',decode('ffd8ffd9','hex'));
 insert into app.development_seed_player values(seed,card,true,'nearby');
 insert into scout_helpers.players(key,actor,candidate,profile) values('seed',seed,card,'{"scenario":"Incoming like"}');
 perform scout_helpers.manage(cmd||'{"op":"save"}'::jsonb);
 if exists(select from app.swipe_like where sender_user_id=seed) then raise exception 'Save sent likes'; end if;
 begin
   perform scout_helpers.manage(cmd||'{"likeTarget":null}'::jsonb);
   raise exception 'Null target accepted';
 exception when invalid_parameter_value then null; end;
 perform scout_helpers.manage(cmd||jsonb_build_object('likeTarget',a));
 if (select count(*) from app.swipe_like where sender_user_id=seed)<>1
   or not exists(select from app.swipe_like where sender_user_id=seed and recipient_user_id=a)
   or exists(select from app.development_seed_player where user_id=seed and incoming_like)
 then raise exception 'Target not isolated'; end if;

 insert into app.discovery_exclusion values(b,seed,'block');
 perform scout_helpers.manage(cmd);
 delete from app.discovery_exclusion where actor_id=b and peer_id=seed;
 update app.swipe_profile set profile_data=jsonb_set(profile_data,'{location,latitude}','30') where user_id=seed;
 perform scout_helpers.manage(cmd);
 update app.swipe_profile set profile_data=(select profile_data from app.swipe_profile where user_id=a) where user_id=seed;
 insert into app.swipe_action(user_id,candidate_id,decision) values(b,card,'pass');
 perform scout_helpers.manage(cmd);
 if exists(select from app.swipe_action where user_id=seed and candidate_id=(select candidate_id from app.swipe_profile where user_id=b))
 then raise exception 'Excluded, far or passed player got a like'; end if;
 delete from app.swipe_action where user_id=b and candidate_id=card;
 perform scout_helpers.manage(cmd);
 perform scout_helpers.manage(cmd);
 if (select count(*) from app.swipe_like where sender_user_id=seed)<>2 then raise exception 'Expected one like per demo'; end if;
end$$;
rollback to incoming_likes;
select set_config('scout.actor', user_low::text,true) as first_actor, user_high as second_actor from app.swipe_match \gset
set local role scout_app_runtime;
insert into app.match_message(match_id,position,client_message_id,body)
 select match_id,1,gen_random_uuid(),'Hello' from app.swipe_match;
select set_config('scout.actor', :'second_actor',true) as reply_actor \gset
insert into app.match_message(match_id,position,client_message_id,body)
 select match_id,2,gen_random_uuid(),'Hey' from app.swipe_match;
do $$begin
 if (select count(distinct sender_id) from app.match_message)<>2 then raise exception 'Missing conversation'; end if;
end$$;
insert into app.message_read_position(match_id,position) select match_id,1 from app.swipe_match;
update app.message_read_position set position=2;
update app.message_read_position set position=2;
reset role;
do $$begin
 if (select count(*) from realtime.messages)<>6 or exists (
   select from realtime.messages where private is not true or event is distinct from 'messages_changed'
   or payload is distinct from '{"version":1}'::jsonb
 ) then raise exception 'Unexpected broadcast shape or retry'; end if;
end$$;
select set_config('test.uid', :'first_actor',true) as uid,set_config('test.topic','scout:messages:'||:'first_actor',true) \gset auth_
set local role authenticated;
do $$begin
 if (select count(*) from realtime.messages)<>2 then raise exception 'Wrong sender notifications'; end if;
end$$;
reset role;
-- Deliberately add a permissive policy to catch authorization regressions.
create policy broad_test on realtime.messages for all to authenticated,anon using(true) with check(true);
select set_config('test.topic','scout:messages:'||:'second_actor',true) as topic \gset
set local role authenticated;
do $$begin
 if exists(select from realtime.messages) then raise exception 'Foreign channel visible'; end if;
 begin
   insert into realtime.messages(topic,extension) values(realtime.topic(),'broadcast');
   raise exception 'Client publish succeeded';
 exception when insufficient_privilege then null; end;
end$$;
select set_config('test.uid', :'second_actor',true) as uid \gset
do $$begin
 if (select count(*) from realtime.messages)<>4 then raise exception 'Reader notifications incorrect'; end if;
 update realtime.messages set event='spoof';
 if found then raise exception 'Client edit succeeded'; end if;
 delete from realtime.messages;
 if found then raise exception 'Client deletion succeeded'; end if;
 begin
   insert into realtime.messages(topic,extension) values(realtime.topic(),'broadcast');
   raise exception 'Own channel publish succeeded';
 exception when insufficient_privilege then null; end;
end$$;
set local role anon;
do $$begin
 if exists(select from realtime.messages) then raise exception 'Anonymous read'; end if;
end$$;
reset role;
rollback;
do $$begin
 if exists(select from realtime.messages) or exists(select from app.match_message)
 then raise exception 'Rolled back event persisted'; end if;
end$$;
