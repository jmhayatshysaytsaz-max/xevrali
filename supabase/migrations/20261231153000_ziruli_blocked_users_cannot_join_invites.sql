-- Prevent blocked accounts from joining a group through an otherwise valid invite.
create or replace function public.join_conversation_by_invite(p_code text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_conversation uuid;
begin
  if v_me is null then
    raise exception 'Authentication required';
  end if;

  select ci.conversation_id into v_conversation
  from public.conversation_invites ci
  where ci.code = p_code
    and ci.revoked_at is null
    and (ci.expires_at is null or ci.expires_at > now())
  limit 1;

  if v_conversation is null then
    raise exception 'Invite is invalid or expired';
  end if;

  if exists (
    select 1 from public.conversation_members cm
    where cm.conversation_id = v_conversation
      and cm.user_id = v_me
      and cm.banned_at is not null
  ) then
    raise exception 'You are banned from this conversation.';
  end if;

  if private.is_user_blocked_in_conversation(v_conversation) then
    raise exception 'You cannot join a conversation because a block exists between its members.';
  end if;

  insert into public.conversation_members(conversation_id, user_id, role)
  values (v_conversation, v_me, 'member')
  on conflict (conversation_id, user_id) do nothing;

  return v_conversation;
end;
$$;
