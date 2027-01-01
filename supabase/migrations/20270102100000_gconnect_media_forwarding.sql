-- Register forwarded media as a new message while retaining the source-message link.
-- The client uploads bytes to the destination conversation path first; this RPC
-- validates both conversations and records the source attachment metadata atomically.
create or replace function public.gconnect_register_forwarded_attachment(
  source_message uuid,
  target_conversation uuid,
  request_nonce uuid,
  object_path text,
  display_file_name text
) returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $function$
declare
  me uuid := auth.uid();
  source_row public.gconnect_messages%rowtype;
  source_attachment public.gconnect_attachments%rowtype;
  target_kind text;
  target_role text;
  other_user uuid;
  can_send_messages boolean := true;
  can_send_media boolean := true;
  can_send_files boolean := true;
  is_media boolean := false;
  new_message_id uuid;
  existing_message_id uuid;
  expected_prefix text;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if request_nonce is null then raise exception 'Request identifier is required'; end if;
  if display_file_name is null or display_file_name !~ '^[A-Za-z0-9._-]{1,100}$' then
    raise exception 'نام فایل معتبر نیست';
  end if;

  select m.* into source_row
  from public.gconnect_messages m
  where m.id = source_message
    and m.deleted_at is null
    and public.gconnect_is_member(m.conversation_id);
  if not found then raise exception 'پیام اصلی در دسترس نیست'; end if;

  select a.* into source_attachment
  from public.gconnect_attachments a
  where a.message_id = source_message;
  if not found then raise exception 'پیام اصلی پیوست قابل فوروارد ندارد'; end if;
  if source_attachment.byte_size <= 0 or source_attachment.byte_size > 20971520 then
    raise exception 'حجم فایل اصلی قابل فوروارد نیست';
  end if;

  select c.kind, m.role into target_kind, target_role
  from public.gconnect_conversations c
  join public.gconnect_conversation_members m on m.conversation_id = c.id
  where c.id = target_conversation
    and m.user_id = me
    and m.banned_at is null;
  if target_kind is null then raise exception 'دسترسی به گفتگوی مقصد ندارید'; end if;

  if target_kind = 'channel' and target_role not in ('owner','admin') then
    raise exception 'فقط مدیران کانال می‌توانند رسانه منتشر کنند';
  end if;

  if target_kind = 'direct' then
    select m.user_id into other_user
    from public.gconnect_conversation_members m
    where m.conversation_id = target_conversation
      and m.user_id <> me
      and m.banned_at is null
    limit 1;
    if other_user is null or exists (
      select 1 from public.gconnect_blocked_users b
      where (b.owner_id = me and b.blocked_id = other_user)
         or (b.owner_id = other_user and b.blocked_id = me)
    ) then
      raise exception 'فوروارد به این کاربر امکان‌پذیر نیست';
    end if;
  end if;

  select
    coalesce(r.can_send_messages, true),
    coalesce(r.can_send_media, true),
    coalesce(r.can_send_files, true)
  into can_send_messages, can_send_media, can_send_files
  from (select 1) seed
  left join public.gconnect_member_restrictions r
    on r.conversation_id = target_conversation and r.user_id = me;
  is_media := source_attachment.mime_type like 'image/%'
    or source_attachment.mime_type like 'video/%'
    or source_attachment.mime_type like 'audio/%';

  if not can_send_messages
     or (is_media and not can_send_media)
     or (not is_media and not can_send_files) then
    raise exception 'محدودیت‌های مدیر گروه اجازهٔ ارسال این پیوست را نمی‌دهد';
  end if;

  expected_prefix := target_conversation::text || '/' || me::text || '/' || request_nonce::text || '_';
  if left(coalesce(object_path,''), length(expected_prefix)) <> expected_prefix then
    raise exception 'مسیر فایل مقصد معتبر نیست';
  end if;

  insert into public.gconnect_messages(
    conversation_id, sender_id, client_nonce, body, message_type, forwarded_from_id
  )
  values(
    target_conversation, me, request_nonce, display_file_name,
    source_row.message_type, source_row.id
  )
  on conflict (sender_id, client_nonce) do nothing
  returning id into new_message_id;

  if new_message_id is null then
    select m.id into existing_message_id
    from public.gconnect_messages m
    where m.sender_id = me and m.client_nonce = request_nonce;
    if existing_message_id is not null and exists (
      select 1 from public.gconnect_attachments a
      where a.message_id = existing_message_id and a.storage_path = object_path
    ) then
      return existing_message_id;
    end if;
    raise exception 'شناسهٔ درخواست قبلاً برای پیام دیگری استفاده شده است';
  end if;

  insert into public.gconnect_attachments(
    message_id, owner_id, storage_path, mime_type, byte_size
  )
  values(
    new_message_id, me, object_path, source_attachment.mime_type, source_attachment.byte_size
  );

  update public.gconnect_conversations
  set updated_at = now()
  where id = target_conversation;

  return new_message_id;
end;
$function$;

revoke all on function public.gconnect_register_forwarded_attachment(uuid,uuid,uuid,text,text) from public, anon;
grant execute on function public.gconnect_register_forwarded_attachment(uuid,uuid,uuid,text,text) to authenticated;
