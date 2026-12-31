-- Per-user conversation controls and safe chat write access.
-- Existing accounts, conversations and message rows are preserved.

create table if not exists public.conversation_preferences (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  is_favorite boolean not null default false,
  is_muted boolean not null default false,
  hidden_at timestamptz,
  theme_key text not null default 'default',
  updated_at timestamptz not null default now(),
  primary key (conversation_id, user_id),
  constraint conversation_preferences_theme_key_check
    check (theme_key in ('default', 'emerald', 'midnight', 'wood', 'ocean'))
);

create table if not exists public.user_blocks (
  blocker_id uuid not null references auth.users(id) on delete cascade,
  blocked_id uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id),
  constraint user_blocks_no_self_block check (blocker_id <> blocked_id)
);

alter table public.conversation_preferences enable row level security;
alter table public.user_blocks enable row level security;

drop policy if exists "users read own conversation preferences" on public.conversation_preferences;
create policy "users read own conversation preferences"
  on public.conversation_preferences for select to authenticated
  using (user_id = (select auth.uid()));

drop policy if exists "users insert own conversation preferences" on public.conversation_preferences;
create policy "users insert own conversation preferences"
  on public.conversation_preferences for insert to authenticated
  with check (
    user_id = (select auth.uid())
    and private.is_conversation_member(conversation_id)
  );

drop policy if exists "users update own conversation preferences" on public.conversation_preferences;
create policy "users update own conversation preferences"
  on public.conversation_preferences for update to authenticated
  using (user_id = (select auth.uid()) and private.is_conversation_member(conversation_id))
  with check (user_id = (select auth.uid()) and private.is_conversation_member(conversation_id));

drop policy if exists "users delete own conversation preferences" on public.conversation_preferences;
create policy "users delete own conversation preferences"
  on public.conversation_preferences for delete to authenticated
  using (user_id = (select auth.uid()));

drop policy if exists "users read own blocks" on public.user_blocks;
create policy "users read own blocks"
  on public.user_blocks for select to authenticated
  using (blocker_id = (select auth.uid()));

drop policy if exists "users block in direct conversations" on public.user_blocks;
create policy "users block in direct conversations"
  on public.user_blocks for insert to authenticated
  with check (
    blocker_id = (select auth.uid())
    and exists (
      select 1
      from public.conversation_members mine
      join public.conversation_members theirs
        on theirs.conversation_id = mine.conversation_id
       and theirs.user_id = blocked_id
      join public.conversations c on c.id = mine.conversation_id
      where mine.user_id = (select auth.uid())
        and c.kind = 'direct'
    )
  );

drop policy if exists "users unblock own blocks" on public.user_blocks;
create policy "users unblock own blocks"
  on public.user_blocks for delete to authenticated
  using (blocker_id = (select auth.uid()));

grant select, insert, update, delete on public.conversation_preferences to authenticated;
grant select, insert, delete on public.user_blocks to authenticated;

-- Restore member-only writes. The earlier lockdown left the client with read-only
-- message access, which made normal sends and media posts fail.
grant insert, update on public.messages to authenticated;
grant insert on public.message_attachments to authenticated;

drop policy if exists "members send own messages" on public.messages;
create policy "members send own messages"
  on public.messages for insert to authenticated
  with check (
    sender_id = (select auth.uid())
    and private.is_conversation_member(conversation_id)
    and not exists (
      select 1
      from public.conversation_members other_member
      join public.user_blocks b
        on (b.blocker_id = (select auth.uid()) and b.blocked_id = other_member.user_id)
        or (b.blocker_id = other_member.user_id and b.blocked_id = (select auth.uid()))
      where other_member.conversation_id = messages.conversation_id
        and other_member.user_id <> (select auth.uid())
    )
  );

drop policy if exists "users edit own messages" on public.messages;
create policy "users edit own messages"
  on public.messages for update to authenticated
  using (sender_id = (select auth.uid()) and private.is_conversation_member(conversation_id))
  with check (sender_id = (select auth.uid()) and private.is_conversation_member(conversation_id));

drop policy if exists "members add own attachment metadata" on public.message_attachments;
create policy "members add own attachment metadata"
  on public.message_attachments for insert to authenticated
  with check (
    uploaded_by = (select auth.uid())
    and exists (
      select 1 from public.messages m
      where m.id = message_id
        and m.sender_id = (select auth.uid())
        and private.is_conversation_member(m.conversation_id)
    )
  );

drop policy if exists "ziruli members upload conversation media" on storage.objects;
create policy "ziruli members upload conversation media"
  on storage.objects for insert to authenticated
  with check (
    bucket_id = 'ziruli-media'
    and array_length(storage.foldername(name), 1) >= 2
    and (storage.foldername(name))[2] = ((select auth.uid()))::text
    and private.is_conversation_member(((storage.foldername(name))[1])::uuid)
  );

-- Leave only group/channel conversations; transfer ownership if needed.
create or replace function public.leave_group(p_conversation_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_me uuid := auth.uid();
  v_kind text;
  v_role text;
  v_next_owner uuid;
begin
  if v_me is null then raise exception 'Authentication required'; end if;

  select c.kind, cm.role into v_kind, v_role
  from public.conversations c
  join public.conversation_members cm on cm.conversation_id = c.id
  where c.id = p_conversation_id and cm.user_id = v_me;

  if v_kind is null then raise exception 'Conversation not found or not a member'; end if;
  if v_kind = 'direct' then raise exception 'Private conversations cannot be left as groups'; end if;

  delete from public.conversation_members
  where conversation_id = p_conversation_id and user_id = v_me;

  if v_role = 'owner' then
    select user_id into v_next_owner
    from public.conversation_members
    where conversation_id = p_conversation_id
    order by
      case role when 'admin' then 0 else 1 end,
      joined_at asc
    limit 1;

    if v_next_owner is not null then
      update public.conversation_members
      set role = 'owner'
      where conversation_id = p_conversation_id and user_id = v_next_owner;
    end if;
  end if;
end;
$function$;

revoke all on function public.leave_group(uuid) from public, anon;
grant execute on function public.leave_group(uuid) to authenticated;

