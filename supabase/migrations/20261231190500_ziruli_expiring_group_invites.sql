create or replace function public.create_conversation_invite(
  p_conversation_id uuid,
  p_expires_in_hours integer
)
returns text
language plpgsql
security invoker
set search_path = ''
as $$
declare
  invite_code text := replace(gen_random_uuid()::text, '-', '');
  expiry timestamptz;
begin
  if (select auth.uid()) is null then
    raise exception 'Authentication required';
  end if;
  if not private.is_conversation_admin(p_conversation_id) then
    raise exception 'Only group administrators can create invite codes.';
  end if;
  if p_expires_in_hours is not null and p_expires_in_hours not between 1 and 720 then
    raise exception 'Invite expiry must be between 1 and 720 hours.';
  end if;
  if p_expires_in_hours is not null then
    expiry := now() + make_interval(hours => p_expires_in_hours);
  end if;
  insert into public.conversation_invites(conversation_id, code, created_by, expires_at)
  values (p_conversation_id, invite_code, (select auth.uid()), expiry);
  return invite_code;
end;
$$;

revoke all on function public.create_conversation_invite(uuid, integer) from public;
revoke all on function public.create_conversation_invite(uuid, integer) from anon;
grant execute on function public.create_conversation_invite(uuid, integer) to authenticated;
