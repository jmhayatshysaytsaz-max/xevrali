revoke update on table public.profiles from authenticated;
grant update (full_name, avatar_path, bio, presence, last_seen_at, privacy)
on table public.profiles to authenticated;

create or replace function public.create_conversation_invite(p_conversation_id uuid)
returns text
language plpgsql
security invoker
set search_path = ''
as $$
declare
  invite_code text := replace(gen_random_uuid()::text, '-', '');
begin
  if auth.uid() is null then
    raise exception 'Authentication required';
  end if;
  if not private.is_conversation_admin(p_conversation_id) then
    raise exception 'Only group administrators can create invite codes.';
  end if;
  insert into public.conversation_invites(conversation_id, code, created_by)
  values (p_conversation_id, invite_code, auth.uid());
  return invite_code;
end;
$$;
revoke all on function public.create_conversation_invite(uuid) from public;
revoke all on function public.create_conversation_invite(uuid) from anon;
grant execute on function public.create_conversation_invite(uuid) to authenticated;
