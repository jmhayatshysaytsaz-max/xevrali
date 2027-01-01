alter table public.conversations
  add column if not exists group_allow_messages boolean not null default true,
  add column if not exists group_allow_media boolean not null default true,
  add column if not exists group_allow_files boolean not null default true,
  add column if not exists group_allow_group_calls boolean not null default false;

create table if not exists public.ziruli_group_calls (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  started_by uuid not null references auth.users(id) on delete cascade,
  status text not null default 'active' check (status in ('active','ended')),
  created_at timestamptz not null default now(),
  ended_at timestamptz
);
create unique index if not exists ziruli_one_active_group_call_per_conversation
  on public.ziruli_group_calls(conversation_id) where status='active';
create index if not exists ziruli_group_calls_conversation_created_idx
  on public.ziruli_group_calls(conversation_id,created_at desc);

create table if not exists public.ziruli_group_call_participants (
  call_id uuid not null references public.ziruli_group_calls(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  state text not null default 'joined' check (state in ('joined','left')),
  mic_muted boolean not null default false,
  joined_at timestamptz not null default now(),
  last_seen_at timestamptz not null default now(),
  left_at timestamptz,
  primary key(call_id,user_id)
);
create index if not exists ziruli_group_call_participants_presence_idx
  on public.ziruli_group_call_participants(call_id,state,last_seen_at desc);

create table if not exists public.ziruli_group_call_links (
  id uuid primary key default gen_random_uuid(),
  call_id uuid not null references public.ziruli_group_calls(id) on delete cascade,
  caller_id uuid not null references auth.users(id) on delete cascade,
  callee_id uuid not null references auth.users(id) on delete cascade,
  offer jsonb not null,
  answer jsonb,
  status text not null default 'pending' check (status in ('pending','accepted','closed')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint ziruli_group_call_link_distinct_users check (caller_id <> callee_id),
  constraint ziruli_group_call_link_unique_pair unique(call_id,caller_id,callee_id)
);
create index if not exists ziruli_group_call_links_call_idx
  on public.ziruli_group_call_links(call_id,status,created_at);

create table if not exists public.ziruli_group_call_ice_candidates (
  id uuid primary key default gen_random_uuid(),
  link_id uuid not null references public.ziruli_group_call_links(id) on delete cascade,
  sender_id uuid not null references auth.users(id) on delete cascade,
  candidate jsonb not null,
  created_at timestamptz not null default now()
);
create index if not exists ziruli_group_call_ice_link_created_idx
  on public.ziruli_group_call_ice_candidates(link_id,created_at);

alter table public.ziruli_group_calls enable row level security;
alter table public.ziruli_group_call_participants enable row level security;
alter table public.ziruli_group_call_links enable row level security;
alter table public.ziruli_group_call_ice_candidates enable row level security;

revoke all on public.ziruli_group_calls from public, anon;
revoke all on public.ziruli_group_call_participants from public, anon;
revoke all on public.ziruli_group_call_links from public, anon;
revoke all on public.ziruli_group_call_ice_candidates from public, anon;
grant select on public.ziruli_group_calls to authenticated;
grant select on public.ziruli_group_call_participants to authenticated;
grant select,insert,update on public.ziruli_group_call_links to authenticated;
grant select,insert on public.ziruli_group_call_ice_candidates to authenticated;

drop policy if exists ziruli_group_calls_member_select on public.ziruli_group_calls;
create policy ziruli_group_calls_member_select on public.ziruli_group_calls
for select to authenticated
using (private.is_conversation_member(conversation_id));

drop policy if exists ziruli_group_call_participants_member_select on public.ziruli_group_call_participants;
create policy ziruli_group_call_participants_member_select on public.ziruli_group_call_participants
for select to authenticated
using (
  exists (
    select 1 from public.ziruli_group_calls gc
    where gc.id=call_id and private.is_conversation_member(gc.conversation_id)
  )
);

drop policy if exists ziruli_group_call_links_participant_select on public.ziruli_group_call_links;
create policy ziruli_group_call_links_participant_select on public.ziruli_group_call_links
for select to authenticated
using (
  exists (
    select 1 from public.ziruli_group_call_participants gp
    where gp.call_id=ziruli_group_call_links.call_id
      and gp.user_id=(select auth.uid()) and gp.state='joined'
  )
);

drop policy if exists ziruli_group_call_links_joined_insert on public.ziruli_group_call_links;
create policy ziruli_group_call_links_joined_insert on public.ziruli_group_call_links
for insert to authenticated
with check (
  caller_id=(select auth.uid())
  and exists (
    select 1 from public.ziruli_group_call_participants caller
    join public.ziruli_group_call_participants callee
      on callee.call_id=caller.call_id
    where caller.call_id=ziruli_group_call_links.call_id
      and caller.user_id=caller_id and caller.state='joined'
      and callee.user_id=callee_id and callee.state='joined'
  )
);

drop policy if exists ziruli_group_call_links_receiver_update on public.ziruli_group_call_links;
create policy ziruli_group_call_links_receiver_update on public.ziruli_group_call_links
for update to authenticated
using (
  callee_id=(select auth.uid())
  and exists (
    select 1 from public.ziruli_group_call_participants gp
    where gp.call_id=ziruli_group_call_links.call_id
      and gp.user_id=(select auth.uid()) and gp.state='joined'
  )
)
with check (
  callee_id=(select auth.uid())
  and exists (
    select 1 from public.ziruli_group_call_participants gp
    where gp.call_id=ziruli_group_call_links.call_id
      and gp.user_id=(select auth.uid()) and gp.state='joined'
  )
);

drop policy if exists ziruli_group_call_ice_joined_select on public.ziruli_group_call_ice_candidates;
create policy ziruli_group_call_ice_joined_select on public.ziruli_group_call_ice_candidates
for select to authenticated
using (
  exists (
    select 1 from public.ziruli_group_call_links l
    join public.ziruli_group_call_participants gp on gp.call_id=l.call_id
    where l.id=ziruli_group_call_ice_candidates.link_id
      and (l.caller_id=(select auth.uid()) or l.callee_id=(select auth.uid()))
      and gp.user_id=(select auth.uid()) and gp.state='joined'
  )
);

drop policy if exists ziruli_group_call_ice_joined_insert on public.ziruli_group_call_ice_candidates;
create policy ziruli_group_call_ice_joined_insert on public.ziruli_group_call_ice_candidates
for insert to authenticated
with check (
  sender_id=(select auth.uid())
  and exists (
    select 1 from public.ziruli_group_call_links l
    join public.ziruli_group_call_participants sender
      on sender.call_id=l.call_id and sender.user_id=(select auth.uid()) and sender.state='joined'
    join public.ziruli_group_call_participants receiver
      on receiver.call_id=l.call_id and receiver.user_id=case
        when l.caller_id=(select auth.uid()) then l.callee_id else l.caller_id end
       and receiver.state='joined'
    where l.id=ziruli_group_call_ice_candidates.link_id
      and (l.caller_id=(select auth.uid()) or l.callee_id=(select auth.uid()))
  )
);

create or replace function private.guard_ziruli_group_call_link_updates()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.id is distinct from old.id
     or new.call_id is distinct from old.call_id
     or new.caller_id is distinct from old.caller_id
     or new.callee_id is distinct from old.callee_id
     or new.offer is distinct from old.offer
     or new.created_at is distinct from old.created_at then
    raise exception 'Group call link identity and offer are immutable' using errcode='42501';
  end if;
  if (select auth.uid()) is distinct from old.callee_id then
    raise exception 'Only the receiving participant may accept a group call link' using errcode='42501';
  end if;
  if old.answer is not null or new.answer is null or new.status <> 'accepted' then
    raise exception 'A group call link can only be accepted once with an answer' using errcode='42501';
  end if;
  new.updated_at := now();
  return new;
end;
$$;
drop trigger if exists ziruli_guard_group_call_link_updates on public.ziruli_group_call_links;
create trigger ziruli_guard_group_call_link_updates
before update on public.ziruli_group_call_links
for each row execute function private.guard_ziruli_group_call_link_updates();

create or replace function public.ziruli_join_group_call(p_call_id uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_conversation_id uuid;
  v_kind text;
  v_enabled boolean;
  v_count integer;
begin
  if v_me is null then raise exception 'Authentication required'; end if;

  select conversation_id into v_conversation_id
  from public.ziruli_group_calls where id=p_call_id;
  if v_conversation_id is null then raise exception 'Group call not found'; end if;

  select kind,group_allow_group_calls into v_kind,v_enabled
  from public.conversations where id=v_conversation_id for update;
  if v_kind <> 'group' then raise exception 'Only groups support group calls'; end if;
  if not coalesce(v_enabled,false) then raise exception 'Group audio calls are disabled by an administrator'; end if;
  if not private.is_conversation_member(v_conversation_id,v_me) then
    raise exception 'You are not an active group member';
  end if;

  perform 1 from public.ziruli_group_calls
  where id=p_call_id and status='active' for update;
  if not found then raise exception 'This group call has already ended'; end if;

  update public.ziruli_group_call_participants
  set state='left',left_at=now()
  where call_id=p_call_id and state='joined'
    and last_seen_at < now()-interval '30 seconds';

  select count(*) into v_count
  from public.ziruli_group_call_participants
  where call_id=p_call_id and state='joined'
    and last_seen_at >= now()-interval '30 seconds';

  if not exists (
    select 1 from public.ziruli_group_call_participants
    where call_id=p_call_id and user_id=v_me and state='joined'
  ) and v_count >= 4 then
    raise exception 'A group call can have up to 4 participants at a time';
  end if;

  insert into public.ziruli_group_call_participants(call_id,user_id,state,mic_muted,joined_at,last_seen_at,left_at)
  values (p_call_id,v_me,'joined',false,now(),now(),null)
  on conflict(call_id,user_id) do update
    set state='joined',mic_muted=false,joined_at=case
      when public.ziruli_group_call_participants.state='left' then now()
      else public.ziruli_group_call_participants.joined_at end,
      last_seen_at=now(),left_at=null;

  return p_call_id;
end;
$$;

create or replace function public.ziruli_start_group_call(p_conversation_id uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_kind text;
  v_enabled boolean;
  v_call_id uuid;
begin
  if v_me is null then raise exception 'Authentication required'; end if;

  select kind,group_allow_group_calls into v_kind,v_enabled
  from public.conversations where id=p_conversation_id for update;
  if v_kind <> 'group' then raise exception 'Only groups support group calls'; end if;
  if not coalesce(v_enabled,false) then raise exception 'Group audio calls are disabled by an administrator'; end if;
  if not private.is_conversation_member(p_conversation_id,v_me) then
    raise exception 'You are not an active group member';
  end if;

  select id into v_call_id from public.ziruli_group_calls
  where conversation_id=p_conversation_id and status='active'
  order by created_at desc limit 1 for update;

  if v_call_id is null then
    insert into public.ziruli_group_calls(conversation_id,started_by,status)
    values (p_conversation_id,v_me,'active') returning id into v_call_id;
  end if;

  perform public.ziruli_join_group_call(v_call_id);
  return v_call_id;
end;
$$;

create or replace function public.ziruli_group_call_heartbeat(p_call_id uuid,p_mic_muted boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_conversation_id uuid;
  v_enabled boolean;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  select conversation_id into v_conversation_id
  from public.ziruli_group_calls where id=p_call_id;
  if v_conversation_id is null then raise exception 'Group call not found'; end if;
  select group_allow_group_calls into v_enabled
  from public.conversations where id=v_conversation_id;
  if not coalesce(v_enabled,false) or not private.is_conversation_member(v_conversation_id,v_me) then
    raise exception 'Group call is no longer available to this account';
  end if;
  update public.ziruli_group_call_participants
  set last_seen_at=now(),mic_muted=coalesce(p_mic_muted,false)
  where call_id=p_call_id and user_id=v_me and state='joined';
  if not found then raise exception 'You have left this group call'; end if;
  update public.ziruli_group_call_participants
  set state='left',left_at=now()
  where call_id=p_call_id and state='joined'
    and last_seen_at < now()-interval '30 seconds';
end;
$$;

create or replace function public.ziruli_leave_group_call(p_call_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_conversation_id uuid;
  v_started_by uuid;
  v_next_host uuid;
  v_remaining integer;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  select conversation_id,started_by into v_conversation_id,v_started_by
  from public.ziruli_group_calls where id=p_call_id;
  if v_conversation_id is null then return; end if;
  perform 1 from public.conversations where id=v_conversation_id for update;
  perform 1 from public.ziruli_group_calls where id=p_call_id for update;

  update public.ziruli_group_call_participants
  set state='left',left_at=now(),last_seen_at=now()
  where call_id=p_call_id and user_id=v_me and state='joined';

  if v_started_by=v_me then
    select gp.user_id into v_next_host
    from public.ziruli_group_call_participants gp
    join public.conversation_members cm
      on cm.conversation_id=v_conversation_id and cm.user_id=gp.user_id
    where gp.call_id=p_call_id and gp.state='joined'
      and gp.last_seen_at >= now()-interval '30 seconds'
      and cm.banned_at is null
    order by case when cm.role in ('owner','admin') then 0 else 1 end,gp.joined_at
    limit 1;
    if v_next_host is not null then
      update public.ziruli_group_calls set started_by=v_next_host where id=p_call_id;
    end if;
  end if;

  select count(*) into v_remaining from public.ziruli_group_call_participants
  where call_id=p_call_id and state='joined'
    and last_seen_at >= now()-interval '30 seconds';
  if v_remaining=0 then
    update public.ziruli_group_calls set status='ended',ended_at=now()
    where id=p_call_id and status='active';
    update public.ziruli_group_call_links set status='closed',updated_at=now()
    where call_id=p_call_id;
  end if;
end;
$$;

create or replace function public.ziruli_end_group_call(p_call_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_conversation_id uuid;
  v_started_by uuid;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  select conversation_id,started_by into v_conversation_id,v_started_by
  from public.ziruli_group_calls where id=p_call_id;
  if v_conversation_id is null then raise exception 'Group call not found'; end if;
  if not private.is_conversation_member(v_conversation_id,v_me) then
    raise exception 'You are not an active group member';
  end if;
  if v_started_by<>v_me and not private.is_conversation_admin(v_conversation_id,v_me) then
    raise exception 'Only the call host or a group administrator can end the call for everyone';
  end if;
  perform 1 from public.conversations where id=v_conversation_id for update;
  update public.ziruli_group_calls set status='ended',ended_at=now()
  where id=p_call_id and status='active';
  update public.ziruli_group_call_participants
  set state='left',left_at=now()
  where call_id=p_call_id and state='joined';
  update public.ziruli_group_call_links set status='closed',updated_at=now()
  where call_id=p_call_id;
end;
$$;

revoke all on function public.ziruli_join_group_call(uuid) from public,anon;
revoke all on function public.ziruli_start_group_call(uuid) from public,anon;
revoke all on function public.ziruli_group_call_heartbeat(uuid,boolean) from public,anon;
revoke all on function public.ziruli_leave_group_call(uuid) from public,anon;
revoke all on function public.ziruli_end_group_call(uuid) from public,anon;
grant execute on function public.ziruli_join_group_call(uuid) to authenticated;
grant execute on function public.ziruli_start_group_call(uuid) to authenticated;
grant execute on function public.ziruli_group_call_heartbeat(uuid,boolean) to authenticated;
grant execute on function public.ziruli_leave_group_call(uuid) to authenticated;
grant execute on function public.ziruli_end_group_call(uuid) to authenticated;

create or replace function private.enforce_ziruli_member_restrictions()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  conversation_kind text;
  allow_messages boolean;
  allow_media boolean;
  allow_files boolean;
  restriction_row public.member_restrictions%rowtype;
  is_file boolean := false;
  is_media boolean := false;
  has_link boolean := false;
begin
  select c.kind,c.group_allow_messages,c.group_allow_media,c.group_allow_files
  into conversation_kind,allow_messages,allow_media,allow_files
  from public.conversations c
  where c.id=new.conversation_id;

  if conversation_kind is distinct from 'group' then
    return new;
  end if;

  is_file := new.message_type in ('file','document');
  is_media := new.message_type in ('image','video','audio','voice','media');
  has_link := coalesce(new.body,'') ~* '(https?://|www[.])';

  if not coalesce(allow_messages,true)
     and new.message_type not in ('file','document','image','video','audio','voice','media','system') then
    raise exception 'ZIRULI_GROUP_MESSAGES_DISABLED';
  end if;
  if is_media and not coalesce(allow_media,true) then
    raise exception 'ZIRULI_GROUP_MEDIA_DISABLED';
  end if;
  if is_file and not coalesce(allow_files,true) then
    raise exception 'ZIRULI_GROUP_FILES_DISABLED';
  end if;

  select mr.* into restriction_row
  from public.member_restrictions mr
  where mr.conversation_id=new.conversation_id
    and mr.user_id=new.sender_id
    and (mr.expires_at is null or mr.expires_at>now())
  order by mr.created_at desc limit 1;

  if not found then return new; end if;
  if not restriction_row.can_send_messages then raise exception 'ZIRULI_RESTRICTED_MESSAGES'; end if;
  if is_media and not restriction_row.can_send_media then raise exception 'ZIRULI_RESTRICTED_MEDIA'; end if;
  if is_file and not restriction_row.can_send_files then raise exception 'ZIRULI_RESTRICTED_FILES'; end if;
  if has_link and not restriction_row.can_send_links then raise exception 'ZIRULI_RESTRICTED_LINKS'; end if;
  return new;
end;
$$;
drop trigger if exists ziruli_enforce_member_restrictions on public.messages;
create trigger ziruli_enforce_member_restrictions
before insert or update of body,message_type on public.messages
for each row execute function private.enforce_ziruli_member_restrictions();

create or replace function private.end_group_calls_when_disabled()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if old.group_allow_group_calls is distinct from new.group_allow_group_calls
     and new.group_allow_group_calls=false then
    update public.ziruli_group_calls
    set status='ended',ended_at=now()
    where conversation_id=new.id and status='active';
    update public.ziruli_group_call_participants p
    set state='left',left_at=now()
    from public.ziruli_group_calls gc
    where gc.id=p.call_id and gc.conversation_id=new.id and p.state='joined';
    update public.ziruli_group_call_links l
    set status='closed',updated_at=now()
    from public.ziruli_group_calls gc
    where gc.id=l.call_id and gc.conversation_id=new.id;
  end if;
  return new;
end;
$$;
drop trigger if exists ziruli_end_group_calls_when_disabled on public.conversations;
create trigger ziruli_end_group_calls_when_disabled
after update of group_allow_group_calls on public.conversations
for each row execute function private.end_group_calls_when_disabled();

create or replace function private.guard_ziruli_member_restriction_role()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_my_role text;
  v_target_role text;
begin
  if v_me is null or new.restricted_by<>v_me then
    raise exception 'Restriction changes must be performed by the signed-in administrator' using errcode='42501';
  end if;
  if new.user_id=v_me then raise exception 'Administrators cannot restrict themselves' using errcode='42501'; end if;
  select role into v_my_role from public.conversation_members
    where conversation_id=new.conversation_id and user_id=v_me and banned_at is null;
  select role into v_target_role from public.conversation_members
    where conversation_id=new.conversation_id and user_id=new.user_id and banned_at is null;
  if v_my_role not in ('owner','admin') or v_target_role is null then
    raise exception 'Invalid group member restriction target' using errcode='42501';
  end if;
  if v_target_role='owner' or (v_target_role='admin' and v_my_role<>'owner') then
    raise exception 'Only the group owner may restrict another administrator' using errcode='42501';
  end if;
  return new;
end;
$$;
drop trigger if exists ziruli_guard_member_restriction_role on public.member_restrictions;
create trigger ziruli_guard_member_restriction_role
before insert or update on public.member_restrictions
for each row execute function private.guard_ziruli_member_restriction_role();

drop policy if exists "ziruli members upload conversation media" on storage.objects;
create policy "ziruli members upload conversation media" on storage.objects
for insert to authenticated
with check (
  bucket_id='ziruli-media'
  and array_length(storage.foldername(name),1)>=2
  and (storage.foldername(name))[2]=(select auth.uid())::text
  and private.is_conversation_member(((storage.foldername(name))[1])::uuid)
  and exists (
    select 1 from public.conversations c
    where c.id=((storage.foldername(name))[1])::uuid
      and (c.kind<>'group' or c.group_allow_media or c.group_allow_files)
  )
);
