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
rollback;
