-- Split account name from public display name without disturbing existing profiles.
alter table public.profiles
  add column if not exists display_name text not null default '';

update public.profiles
set display_name=full_name
where display_name is null or btrim(display_name)='';

alter table public.profiles
  drop constraint if exists profiles_display_name_length_check;
alter table public.profiles
  add constraint profiles_display_name_length_check
  check (char_length(display_name) <= 80);

drop function if exists public.get_ziruli_profiles(uuid[]);
create function public.get_ziruli_profiles(p_profile_ids uuid[])
returns table(
  id uuid,
  handle text,
  full_name text,
  display_name text,
  avatar_path text,
  bio text,
  presence text,
  last_seen_at timestamptz
)
language sql
stable
security definer
set search_path = ''
as $function$
  select
    p.id,p.handle,p.full_name,p.display_name,
    case
      when p.id=(select auth.uid())
        or coalesce(p.privacy->>'profile_photo','everyone')='everyone'
        or (coalesce(p.privacy->>'profile_photo','everyone')='contacts' and exists (
          select 1 from public.conversation_members mine
          join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
          join public.conversations c on c.id=mine.conversation_id
          where mine.user_id=(select auth.uid()) and theirs.user_id=p.id and c.kind='direct'
        ))
      then p.avatar_path else null
    end as avatar_path,
    p.bio,
    case
      when p.id=(select auth.uid())
        or coalesce(p.privacy->>'online_status','everyone')='everyone'
        or (coalesce(p.privacy->>'online_status','everyone')='contacts' and exists (
          select 1 from public.conversation_members mine
          join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
          join public.conversations c on c.id=mine.conversation_id
          where mine.user_id=(select auth.uid()) and theirs.user_id=p.id and c.kind='direct'
        ))
      then p.presence else null
    end as presence,
    case
      when p.id=(select auth.uid())
        or coalesce(p.privacy->>'last_seen','everyone')='everyone'
        or (coalesce(p.privacy->>'last_seen','everyone')='contacts' and exists (
          select 1 from public.conversation_members mine
          join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
          join public.conversations c on c.id=mine.conversation_id
          where mine.user_id=(select auth.uid()) and theirs.user_id=p.id and c.kind='direct'
        ))
      then p.last_seen_at else null
    end as last_seen_at
  from public.profiles p
  where p.id=any(coalesce(p_profile_ids,'{}'::uuid[]))
    and (
      p.id=(select auth.uid())
      or exists (
        select 1 from public.conversation_members mine
        join public.conversation_members theirs on theirs.conversation_id=mine.conversation_id
        where mine.user_id=(select auth.uid()) and theirs.user_id=p.id
      )
    );
$function$;
grant execute on function public.get_ziruli_profiles(uuid[]) to authenticated;
