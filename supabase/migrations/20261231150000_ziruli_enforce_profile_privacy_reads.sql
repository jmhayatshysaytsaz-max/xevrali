-- Enforce profile visibility at the database boundary.
create or replace function public.get_ziruli_profiles(p_profile_ids uuid[])
returns table (
  id uuid,
  handle text,
  full_name text,
  avatar_path text,
  bio text,
  presence text,
  last_seen_at timestamptz
)
language sql
stable
security definer
set search_path = ''
as $$
  select
    p.id,
    p.handle,
    p.full_name,
    case
      when p.id = (select auth.uid())
        or coalesce(p.privacy->>'profile_photo', 'everyone') = 'everyone'
        or (coalesce(p.privacy->>'profile_photo', 'everyone') = 'contacts' and exists (
          select 1
          from public.conversation_members mine
          join public.conversation_members theirs
            on theirs.conversation_id = mine.conversation_id
          join public.conversations c on c.id = mine.conversation_id
          where mine.user_id = (select auth.uid())
            and theirs.user_id = p.id
            and c.kind = 'direct'
        ))
      then p.avatar_path else null
    end as avatar_path,
    p.bio,
    case
      when p.id = (select auth.uid())
        or coalesce(p.privacy->>'online_status', 'everyone') = 'everyone'
        or (coalesce(p.privacy->>'online_status', 'everyone') = 'contacts' and exists (
          select 1
          from public.conversation_members mine
          join public.conversation_members theirs on theirs.conversation_id = mine.conversation_id
          join public.conversations c on c.id = mine.conversation_id
          where mine.user_id = (select auth.uid()) and theirs.user_id = p.id and c.kind = 'direct'
        ))
      then p.presence else null
    end as presence,
    case
      when p.id = (select auth.uid())
        or coalesce(p.privacy->>'last_seen', 'everyone') = 'everyone'
        or (coalesce(p.privacy->>'last_seen', 'everyone') = 'contacts' and exists (
          select 1
          from public.conversation_members mine
          join public.conversation_members theirs on theirs.conversation_id = mine.conversation_id
          join public.conversations c on c.id = mine.conversation_id
          where mine.user_id = (select auth.uid()) and theirs.user_id = p.id and c.kind = 'direct'
        ))
      then p.last_seen_at else null
    end as last_seen_at
  from public.profiles p
  where p.id = any(coalesce(p_profile_ids, '{}'::uuid[]))
    and (
      p.id = (select auth.uid())
      or exists (
        select 1 from public.conversation_members mine
        join public.conversation_members theirs on theirs.conversation_id = mine.conversation_id
        where mine.user_id = (select auth.uid()) and theirs.user_id = p.id
      )
    );
$$;

revoke all on function public.get_ziruli_profiles(uuid[]) from public, anon;
grant execute on function public.get_ziruli_profiles(uuid[]) to authenticated;

revoke select on public.profiles from anon, authenticated;
grant select (id, handle, full_name, bio, privacy, created_at, updated_at, handle_changed_at, public_code, public_code_confirmed)
  on public.profiles to authenticated;
