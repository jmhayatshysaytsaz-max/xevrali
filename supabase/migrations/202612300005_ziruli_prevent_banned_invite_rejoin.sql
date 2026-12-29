create or replace function public.join_conversation_by_invite(p_code text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := auth.uid();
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
  insert into public.conversation_members(conversation_id, user_id, role)
  values (v_conversation, v_me, 'member')
  on conflict (conversation_id, user_id) do nothing;
  return v_conversation;
end;
$$;
revoke all on function public.join_conversation_by_invite(text) from public;
revoke all on function public.join_conversation_by_invite(text) from anon;
grant execute on function public.join_conversation_by_invite(text) to authenticated;
