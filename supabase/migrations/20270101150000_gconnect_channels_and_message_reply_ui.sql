-- GConnect channel creation, invite support and administrator-only publishing.
-- Existing conversations and messages are preserved.
create or replace function public.gconnect_create_channel(channel_title text, channel_description text default '')
returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare
  me uuid := auth.uid();
  new_id uuid;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if length(trim(coalesce(channel_title,''))) not between 1 and 80 then
    raise exception 'نام کانال باید بین ۱ تا ۸۰ نویسه باشد';
  end if;
  if length(coalesce(channel_description,'')) > 500 then
    raise exception 'توضیحات کانال حداکثر ۵۰۰ نویسه است';
  end if;
  insert into public.gconnect_conversations(kind,title,description,created_by)
  values('channel',trim(channel_title),trim(coalesce(channel_description,'')),me)
  returning id into new_id;
  insert into public.gconnect_conversation_members(conversation_id,user_id,role)
  values(new_id,me,'owner');
  return new_id;
end;
$$;
revoke all on function public.gconnect_create_channel(text,text) from public, anon;
grant execute on function public.gconnect_create_channel(text,text) to authenticated;

create or replace function public.gconnect_create_conversation_invite(target_conversation uuid, valid_hours integer default 168)
returns text
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare me uuid := auth.uid(); token text;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if not exists(
    select 1 from public.gconnect_conversation_members m
    where m.conversation_id=target_conversation and m.user_id=me
      and m.role in ('owner','admin') and m.banned_at is null
  ) then raise exception 'فقط مدیر می‌تواند دعوت بسازد'; end if;
  if not exists(
    select 1 from public.gconnect_conversations c
    where c.id=target_conversation and c.kind in ('group','community','channel')
  ) then raise exception 'این گفتگو قابلیت دعوت ندارد'; end if;
  token := upper(substr(encode(gen_random_bytes(8),'hex'),1,12));
  insert into public.gconnect_conversation_invites(conversation_id,code,created_by,expires_at)
  values(target_conversation,token,me,now()+make_interval(hours=>greatest(1,least(valid_hours,720))));
  return token;
end;
$$;
revoke all on function public.gconnect_create_conversation_invite(uuid,integer) from public, anon;
grant execute on function public.gconnect_create_conversation_invite(uuid,integer) to authenticated;

create or replace function public.gconnect_send_text(
  target_conversation uuid, message_text text, request_nonce uuid,
  reply_message uuid default null
) returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare
  me uuid := auth.uid();
  new_message uuid;
  conversation_kind text;
  my_role text;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if length(trim(coalesce(message_text,'')))=0 or length(message_text)>10000 then
    raise exception 'متن پیام معتبر نیست';
  end if;
  select c.kind,m.role into conversation_kind,my_role
  from public.gconnect_conversations c
  join public.gconnect_conversation_members m on m.conversation_id=c.id
  where c.id=target_conversation and m.user_id=me and m.banned_at is null;
  if conversation_kind is null then raise exception 'دسترسی به گفتگو ندارید'; end if;
  if conversation_kind='channel' and my_role not in ('owner','admin') then
    raise exception 'فقط مدیران کانال می‌توانند پیام منتشر کنند';
  end if;
  if reply_message is not null and not exists(
    select 1 from public.gconnect_messages m
    where m.id=reply_message and m.conversation_id=target_conversation
  ) then raise exception 'پیام پاسخ معتبر نیست'; end if;
  insert into public.gconnect_messages(conversation_id,sender_id,client_nonce,body,message_type,reply_to_id)
  values(target_conversation,me,request_nonce,trim(message_text),'text',reply_message)
  on conflict(sender_id,client_nonce) do update set client_nonce=excluded.client_nonce
  returning id into new_message;
  update public.gconnect_conversations set updated_at=now() where id=target_conversation;
  return new_message;
end;
$$;
revoke all on function public.gconnect_send_text(uuid,text,uuid,uuid) from public, anon;
grant execute on function public.gconnect_send_text(uuid,text,uuid,uuid) to authenticated;

create or replace function public.gconnect_register_attachment(
  target_conversation uuid, display_file_name text, object_path text,
  file_mime_type text, file_byte_size bigint, attachment_type text, request_nonce uuid
) returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare
  me uuid := auth.uid();
  new_id uuid;
  normalized_type text;
  conversation_kind text;
  my_role text;
begin
  if me is null then raise exception 'Authentication required'; end if;
  select c.kind,m.role into conversation_kind,my_role
  from public.gconnect_conversations c
  join public.gconnect_conversation_members m on m.conversation_id=c.id
  where c.id=target_conversation and m.user_id=me and m.banned_at is null;
  if conversation_kind is null then raise exception 'دسترسی به گفتگو ندارید'; end if;
  if conversation_kind='channel' and my_role not in ('owner','admin') then
    raise exception 'فقط مدیران کانال می‌توانند رسانه منتشر کنند';
  end if;
  if file_byte_size<=0 or file_byte_size>20971520 then raise exception 'حجم فایل نامعتبر است'; end if;
  if object_path not like target_conversation::text||'/'||me::text||'/%' then raise exception 'مسیر فایل نامعتبر است'; end if;
  if file_mime_type not in ('image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm','audio/mpeg','audio/mp4','audio/ogg','audio/webm','application/pdf','text/plain','application/zip','application/octet-stream') then
    raise exception 'نوع فایل پشتیبانی نمی‌شود';
  end if;
  normalized_type := case when attachment_type in ('image','video','audio','voice') then attachment_type else 'document' end;
  insert into public.gconnect_messages(conversation_id,sender_id,client_nonce,body,message_type)
  values(target_conversation,me,request_nonce,left(display_file_name,120),normalized_type)
  on conflict(sender_id,client_nonce) do update set client_nonce=excluded.client_nonce
  returning id into new_id;
  insert into public.gconnect_attachments(message_id,owner_id,storage_path,mime_type,byte_size)
  values(new_id,me,object_path,file_mime_type,file_byte_size)
  on conflict(storage_path) do nothing;
  update public.gconnect_conversations set updated_at=now() where id=target_conversation;
  return new_id;
end;
$$;
revoke all on function public.gconnect_register_attachment(uuid,text,text,text,bigint,text,uuid) from public, anon;
grant execute on function public.gconnect_register_attachment(uuid,text,text,text,bigint,text,uuid) to authenticated;

create or replace function public.gconnect_forward_text(source_message uuid, target_conversation uuid, request_nonce uuid)
returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare
  me uuid := auth.uid();
  source_row public.gconnect_messages%rowtype;
  new_id uuid;
  target_kind text;
  target_role text;
begin
  if me is null then raise exception 'Authentication required'; end if;
  select c.kind,m.role into target_kind,target_role
  from public.gconnect_conversations c
  join public.gconnect_conversation_members m on m.conversation_id=c.id
  where c.id=target_conversation and m.user_id=me and m.banned_at is null;
  if target_kind is null then raise exception 'دسترسی به مقصد ندارید'; end if;
  if target_kind='channel' and target_role not in ('owner','admin') then
    raise exception 'فقط مدیران کانال می‌توانند پیام منتشر کنند';
  end if;
  select * into source_row from public.gconnect_messages
  where id=source_message and public.gconnect_is_member(conversation_id);
  if source_row.id is null or source_row.deleted_at is not null then raise exception 'پیام اصلی در دسترس نیست'; end if;
  if source_row.message_type<>'text' then raise exception 'فوروارد رسانه در این مرحله پشتیبانی نمی‌شود'; end if;
  insert into public.gconnect_messages(conversation_id,sender_id,client_nonce,body,message_type,forwarded_from_id)
  values(target_conversation,me,request_nonce,source_row.body,'text',source_row.id)
  on conflict(sender_id,client_nonce) do update set client_nonce=excluded.client_nonce
  returning id into new_id;
  update public.gconnect_conversations set updated_at=now() where id=target_conversation;
  return new_id;
end;
$$;
revoke all on function public.gconnect_forward_text(uuid,uuid,uuid) from public, anon;
grant execute on function public.gconnect_forward_text(uuid,uuid,uuid) to authenticated;


-- Channel members may read the channel, but only current owners/admins may
-- publish, edit or delete channel messages. This also closes the direct REST
-- update path for members who were demoted after publishing.
drop policy if exists "gconnect messages sender update" on public.gconnect_messages;
create policy "gconnect messages sender update" on public.gconnect_messages
for update to authenticated
using (
  sender_id=(select auth.uid())
  and exists (
    select 1
    from public.gconnect_conversations c
    join public.gconnect_conversation_members m on m.conversation_id=c.id
    where c.id=gconnect_messages.conversation_id
      and m.user_id=(select auth.uid())
      and m.banned_at is null
      and (c.kind<>'channel' or m.role in ('owner','admin'))
  )
)
with check (
  sender_id=(select auth.uid())
  and exists (
    select 1
    from public.gconnect_conversations c
    join public.gconnect_conversation_members m on m.conversation_id=c.id
    where c.id=gconnect_messages.conversation_id
      and m.user_id=(select auth.uid())
      and m.banned_at is null
      and (c.kind<>'channel' or m.role in ('owner','admin'))
  )
);
