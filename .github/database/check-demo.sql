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
