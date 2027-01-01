-- Enforce receipt writes and reaction toggles through authenticated, server-validated RPCs.
create or replace function public.gconnect_record_message_receipts(target_message_ids uuid[], mark_read boolean default false)
returns integer language plpgsql security definer set search_path=public,auth,pg_temp as $function$
declare me uuid:=auth.uid(); item record; read_enabled boolean:=true; processed integer:=0;
begin
 if me is null then raise exception 'Authentication required'; end if;
 if coalesce(cardinality(target_message_ids),0)>500 then raise exception 'Too many message receipts in one request'; end if;
 select coalesce(s.read_receipts_enabled,true) into read_enabled from public.gconnect_user_settings s where s.user_id=me;
 read_enabled:=coalesce(read_enabled,true);
 for item in
  select distinct m.id from unnest(coalesce(target_message_ids,'{}'::uuid[])) requested(id)
  join public.gconnect_messages m on m.id=requested.id
  where m.sender_id<>me and public.gconnect_is_member(m.conversation_id) and m.deleted_at is null
 loop
  insert into public.gconnect_message_receipts(message_id,user_id,delivered_at,read_at)
  values(item.id,me,now(),case when mark_read and read_enabled then now() else null end)
  on conflict(message_id,user_id) do update
   set delivered_at=coalesce(public.gconnect_message_receipts.delivered_at,excluded.delivered_at),
       read_at=case when mark_read and read_enabled then coalesce(public.gconnect_message_receipts.read_at,excluded.read_at)
                    else public.gconnect_message_receipts.read_at end;
  processed:=processed+1;
 end loop;
 return processed;
end;$function$;
revoke all on function public.gconnect_record_message_receipts(uuid[],boolean) from public,anon;
grant execute on function public.gconnect_record_message_receipts(uuid[],boolean) to authenticated;
revoke insert,update on public.gconnect_message_receipts from authenticated;
grant select,delete on public.gconnect_message_receipts to authenticated;

create or replace function public.gconnect_toggle_message_reaction(target_message uuid,target_emoji text)
returns boolean language plpgsql security definer set search_path=public,auth,pg_temp as $function$
declare me uuid:=auth.uid(); message_conversation uuid; existing_emoji text; has_existing boolean:=false;
begin
 if me is null then raise exception 'Authentication required'; end if;
 if target_emoji not in ('❤️','👍','😂','😮','😢','🙏') then raise exception 'واکنش انتخاب‌شده معتبر نیست'; end if;
 select m.conversation_id into message_conversation from public.gconnect_messages m
 where m.id=target_message and m.deleted_at is null;
 if message_conversation is null or not public.gconnect_is_member(message_conversation) then
  raise exception 'پیام پیدا نشد یا به آن دسترسی ندارید';
 end if;
 select r.emoji into existing_emoji from public.gconnect_message_reactions r
 where r.message_id=target_message and r.user_id=me;
 has_existing:=found;
 if has_existing and existing_emoji=target_emoji then
  delete from public.gconnect_message_reactions where message_id=target_message and user_id=me;
  return false;
 elsif has_existing then
  update public.gconnect_message_reactions set emoji=target_emoji,created_at=now()
  where message_id=target_message and user_id=me;
  return true;
 else
  insert into public.gconnect_message_reactions(message_id,user_id,emoji) values(target_message,me,target_emoji);
  return true;
 end if;
end;$function$;
revoke all on function public.gconnect_toggle_message_reaction(uuid,text) from public,anon;
grant execute on function public.gconnect_toggle_message_reaction(uuid,text) to authenticated;
revoke insert,update,delete on public.gconnect_message_reactions from authenticated;
grant select on public.gconnect_message_reactions to authenticated;
