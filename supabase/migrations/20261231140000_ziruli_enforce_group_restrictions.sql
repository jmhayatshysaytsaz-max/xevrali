-- Enforce group member restrictions on the database, not only in the Android UI.
create or replace function private.enforce_ziruli_member_restrictions()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  conversation_kind text;
  restriction_row public.member_restrictions%rowtype;
  is_file boolean := false;
  is_media boolean := false;
  has_link boolean := false;
begin
  select c.kind into conversation_kind
  from public.conversations c
  where c.id = new.conversation_id;

  if conversation_kind is distinct from 'group' then
    return new;
  end if;

  select mr.* into restriction_row
  from public.member_restrictions mr
  where mr.conversation_id = new.conversation_id
    and mr.user_id = new.sender_id
    and (mr.expires_at is null or mr.expires_at > now())
  order by mr.created_at desc
  limit 1;

  if not found then
    return new;
  end if;

  is_file := new.message_type in ('file','document');
  is_media := new.message_type in ('image','video','audio','voice','media');
  has_link := coalesce(new.body, '') ~* '(https?://|www\.)';

  if not restriction_row.can_send_messages then
    raise exception 'ZIRULI_RESTRICTED_MESSAGES';
  end if;
  if is_media and not restriction_row.can_send_media then
    raise exception 'ZIRULI_RESTRICTED_MEDIA';
  end if;
  if is_file and not restriction_row.can_send_files then
    raise exception 'ZIRULI_RESTRICTED_FILES';
  end if;
  if has_link and not restriction_row.can_send_links then
    raise exception 'ZIRULI_RESTRICTED_LINKS';
  end if;

  return new;
end;
$$;

drop trigger if exists ziruli_enforce_member_restrictions on public.messages;
create trigger ziruli_enforce_member_restrictions
before insert or update of body, message_type on public.messages
for each row execute function private.enforce_ziruli_member_restrictions();

-- Keep report status controlled by trusted backend/service-role reviewers.
revoke update, delete on public.user_reports from authenticated;
