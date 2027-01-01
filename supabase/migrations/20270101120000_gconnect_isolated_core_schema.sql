-- GConnect isolated data model on the existing Supabase project.
-- All objects are prefixed to keep legacy ZIRULI tables and records untouched.
create extension if not exists pgcrypto;

create table if not exists public.gconnect_profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  public_id char(8) not null unique check (public_id ~ '^[0-9]{8}$'),
  display_name text not null default '',
  username text unique,
  avatar_path text,
  about text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.gconnect_user_settings (
  user_id uuid primary key references public.gconnect_profiles(id) on delete cascade,
  photo_visibility text not null default 'contacts' check (photo_visibility in ('everyone','contacts','nobody')),
  last_seen_visibility text not null default 'contacts' check (last_seen_visibility in ('everyone','contacts','nobody')),
  online_visibility text not null default 'everyone' check (online_visibility in ('everyone','contacts','nobody')),
  read_receipts_enabled boolean not null default true,
  group_invites text not null default 'contacts' check (group_invites in ('everyone','contacts','nobody')),
  updated_at timestamptz not null default now()
);

create table if not exists public.gconnect_devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  device_name text not null default 'Android device',
  platform text not null default 'android',
  push_token text,
  last_active_at timestamptz not null default now(),
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);
create unique index if not exists gconnect_devices_push_token_uq on public.gconnect_devices(push_token) where push_token is not null;

create table if not exists public.gconnect_contacts (
  owner_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  contact_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key(owner_id, contact_id),
  check(owner_id <> contact_id)
);

create table if not exists public.gconnect_blocked_users (
  owner_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  blocked_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key(owner_id, blocked_id),
  check(owner_id <> blocked_id)
);

create table if not exists public.gconnect_conversations (
  id uuid primary key default gen_random_uuid(),
  kind text not null check(kind in ('direct','group','community','channel')),
  title text,
  description text not null default '',
  avatar_path text,
  created_by uuid not null references public.gconnect_profiles(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.gconnect_conversation_members (
  conversation_id uuid not null references public.gconnect_conversations(id) on delete cascade,
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  role text not null default 'member' check(role in ('member','admin','owner')),
  joined_at timestamptz not null default now(),
  muted_until timestamptz,
  archived_at timestamptz,
  primary key(conversation_id,user_id)
);

create table if not exists public.gconnect_messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.gconnect_conversations(id) on delete cascade,
  sender_id uuid not null references public.gconnect_profiles(id),
  client_nonce uuid not null,
  body text,
  message_type text not null default 'text' check(message_type in ('text','image','video','document','audio','voice','location','contact','sticker','system')),
  reply_to_id uuid references public.gconnect_messages(id) on delete set null,
  forwarded_from_id uuid references public.gconnect_messages(id) on delete set null,
  edited_at timestamptz,
  deleted_at timestamptz,
  created_at timestamptz not null default now(),
  unique(sender_id,client_nonce)
);
create index if not exists gconnect_messages_conversation_created_idx on public.gconnect_messages(conversation_id,created_at desc);

create table if not exists public.gconnect_message_receipts (
  message_id uuid not null references public.gconnect_messages(id) on delete cascade,
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  delivered_at timestamptz,
  read_at timestamptz,
  primary key(message_id,user_id)
);

create table if not exists public.gconnect_message_reactions (
  message_id uuid not null references public.gconnect_messages(id) on delete cascade,
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  emoji text not null check(length(emoji) between 1 and 32),
  created_at timestamptz not null default now(),
  primary key(message_id,user_id)
);

create table if not exists public.gconnect_attachments (
  id uuid primary key default gen_random_uuid(),
  message_id uuid not null references public.gconnect_messages(id) on delete cascade,
  owner_id uuid not null references public.gconnect_profiles(id),
  storage_path text not null unique,
  mime_type text not null,
  byte_size bigint not null check(byte_size > 0),
  created_at timestamptz not null default now()
);

create table if not exists public.gconnect_calls (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.gconnect_conversations(id) on delete cascade,
  started_by uuid not null references public.gconnect_profiles(id),
  call_type text not null check(call_type in ('voice','video')),
  status text not null default 'ringing' check(status in ('ringing','active','ended','missed','rejected','failed')),
  started_at timestamptz not null default now(),
  ended_at timestamptz
);

create table if not exists public.gconnect_call_participants (
  call_id uuid not null references public.gconnect_calls(id) on delete cascade,
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  joined_at timestamptz,
  left_at timestamptz,
  primary key(call_id,user_id)
);

-- Create a GConnect profile only when the signed-in user explicitly enters GConnect.
-- This deliberately does not attach a trigger to auth.users, because the same
-- Supabase Auth project also serves the legacy ZIRULI application.
drop trigger if exists gconnect_on_auth_user_created on auth.users;
drop function if exists public.gconnect_handle_new_user();
drop function if exists public.gconnect_generate_public_id();

create or replace function public.gconnect_ensure_profile(requested_name text default '')
returns table(public_id text)
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare
  current_user_id uuid := auth.uid();
  candidate text;
  existing_id text;
begin
  if current_user_id is null then
    raise exception 'Authentication required';
  end if;

  select p.public_id into existing_id
  from public.gconnect_profiles p where p.id = current_user_id;
  if existing_id is not null then
    return query select existing_id;
    return;
  end if;

  for attempt in 1..100 loop
    candidate := lpad((floor(random() * 100000000))::bigint::text, 8, '0');
    begin
      insert into public.gconnect_profiles(id, public_id, display_name)
      values(current_user_id, candidate, left(coalesce(requested_name,''), 80));
      insert into public.gconnect_user_settings(user_id) values(current_user_id);
      return query select candidate;
      return;
    exception when unique_violation then
      select p.public_id into existing_id
      from public.gconnect_profiles p where p.id = current_user_id;
      if existing_id is not null then
        return query select existing_id;
        return;
      end if;
      -- Otherwise retry a public-ID collision.
    end;
  end loop;
  raise exception 'Unable to allocate a unique GConnect ID';
end;
$$;
revoke all on function public.gconnect_ensure_profile(text) from public, anon;
grant execute on function public.gconnect_ensure_profile(text) to authenticated;

create or replace function public.gconnect_is_member(target_conversation uuid)
returns boolean language sql stable security invoker set search_path = public, pg_temp as $$
  select exists(select 1 from public.gconnect_conversation_members m
    where m.conversation_id=target_conversation and m.user_id=(select auth.uid()))
$$;

alter table public.gconnect_profiles enable row level security;
alter table public.gconnect_user_settings enable row level security;
alter table public.gconnect_devices enable row level security;
alter table public.gconnect_contacts enable row level security;
alter table public.gconnect_blocked_users enable row level security;
alter table public.gconnect_conversations enable row level security;
alter table public.gconnect_conversation_members enable row level security;
alter table public.gconnect_messages enable row level security;
alter table public.gconnect_message_receipts enable row level security;
alter table public.gconnect_message_reactions enable row level security;
alter table public.gconnect_attachments enable row level security;
alter table public.gconnect_calls enable row level security;
alter table public.gconnect_call_participants enable row level security;

create policy "gconnect profile discovery" on public.gconnect_profiles for select to authenticated using (true);
create policy "gconnect profile self update" on public.gconnect_profiles for update to authenticated using(id=(select auth.uid())) with check(id=(select auth.uid()));
create policy "gconnect settings own" on public.gconnect_user_settings for all to authenticated using(user_id=(select auth.uid())) with check(user_id=(select auth.uid()));
create policy "gconnect devices own" on public.gconnect_devices for all to authenticated using(user_id=(select auth.uid())) with check(user_id=(select auth.uid()));
create policy "gconnect contacts own" on public.gconnect_contacts for all to authenticated using(owner_id=(select auth.uid())) with check(owner_id=(select auth.uid()));
create policy "gconnect blocks own" on public.gconnect_blocked_users for all to authenticated using(owner_id=(select auth.uid())) with check(owner_id=(select auth.uid()));
create policy "gconnect conversations member read" on public.gconnect_conversations for select to authenticated using(public.gconnect_is_member(id));
create policy "gconnect conversations creator insert" on public.gconnect_conversations for insert to authenticated with check(created_by=(select auth.uid()));
create policy "gconnect members read" on public.gconnect_conversation_members for select to authenticated using(public.gconnect_is_member(conversation_id) or user_id=(select auth.uid()));
create policy "gconnect members self join" on public.gconnect_conversation_members for insert to authenticated with check(user_id=(select auth.uid()));
create policy "gconnect messages member read" on public.gconnect_messages for select to authenticated using(public.gconnect_is_member(conversation_id));
create policy "gconnect messages sender insert" on public.gconnect_messages for insert to authenticated with check(sender_id=(select auth.uid()) and public.gconnect_is_member(conversation_id));
create policy "gconnect messages sender update" on public.gconnect_messages for update to authenticated using(sender_id=(select auth.uid()) and public.gconnect_is_member(conversation_id)) with check(sender_id=(select auth.uid()) and public.gconnect_is_member(conversation_id));
create policy "gconnect receipts participant" on public.gconnect_message_receipts for all to authenticated using(user_id=(select auth.uid()) or exists(select 1 from public.gconnect_messages m where m.id=message_id and m.sender_id=(select auth.uid()))) with check(user_id=(select auth.uid()));
create policy "gconnect reactions member" on public.gconnect_message_reactions for all to authenticated using(exists(select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id))) with check(user_id=(select auth.uid()) and exists(select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id)));
create policy "gconnect attachments participant" on public.gconnect_attachments for all to authenticated using(owner_id=(select auth.uid()) or exists(select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id))) with check(owner_id=(select auth.uid()) and exists(select 1 from public.gconnect_messages m where m.id=message_id and m.sender_id=(select auth.uid())));
create policy "gconnect calls member read" on public.gconnect_calls for select to authenticated using(public.gconnect_is_member(conversation_id));
create policy "gconnect calls participant insert" on public.gconnect_calls for insert to authenticated with check(started_by=(select auth.uid()) and public.gconnect_is_member(conversation_id));
create policy "gconnect call participants read" on public.gconnect_call_participants for select to authenticated using(user_id=(select auth.uid()) or exists(select 1 from public.gconnect_calls c where c.id=call_id and public.gconnect_is_member(c.conversation_id)));
create policy "gconnect call participants self insert" on public.gconnect_call_participants for insert to authenticated with check(user_id=(select auth.uid()));

grant select on public.gconnect_profiles to authenticated;
grant update(display_name,username,avatar_path,about,updated_at) on public.gconnect_profiles to authenticated;
grant all on public.gconnect_user_settings, public.gconnect_devices, public.gconnect_contacts, public.gconnect_blocked_users to authenticated;
grant select,insert on public.gconnect_conversations to authenticated;
grant select,insert on public.gconnect_conversation_members to authenticated;
grant select,insert,update on public.gconnect_messages to authenticated;
grant select,insert,update on public.gconnect_message_receipts, public.gconnect_message_reactions to authenticated;
grant select,insert,delete on public.gconnect_attachments to authenticated;
grant select,insert on public.gconnect_calls, public.gconnect_call_participants to authenticated;


-- Secure direct-chat creation by public eight-digit ID.
create or replace function public.gconnect_open_direct(target_public_id text)
returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare
  me uuid := auth.uid();
  target uuid;
  existing_id uuid;
  new_id uuid;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if target_public_id !~ '^[0-9]{8}$' then raise exception 'شناسه باید ۸ رقم باشد'; end if;
  select id into target from public.gconnect_profiles where public_id=target_public_id;
  if target is null then raise exception 'کاربری با این شناسه پیدا نشد'; end if;
  if target=me then raise exception 'نمی‌توانی با حساب خودت گفتگو بسازی'; end if;
  if exists(select 1 from public.gconnect_blocked_users b where
      (b.owner_id=me and b.blocked_id=target) or (b.owner_id=target and b.blocked_id=me)) then
    raise exception 'امکان شروع گفتگو با این کاربر وجود ندارد';
  end if;

  select c.id into existing_id
  from public.gconnect_conversations c
  join public.gconnect_conversation_members a on a.conversation_id=c.id and a.user_id=me
  join public.gconnect_conversation_members b on b.conversation_id=c.id and b.user_id=target
  where c.kind='direct'
    and (select count(*) from public.gconnect_conversation_members x where x.conversation_id=c.id)=2
  limit 1;
  if existing_id is not null then return existing_id; end if;

  insert into public.gconnect_conversations(kind,created_by)
  values('direct',me) returning id into new_id;
  insert into public.gconnect_conversation_members(conversation_id,user_id,role)
  values(new_id,me,'owner'),(new_id,target,'member');
  return new_id;
end;
$$;
revoke all on function public.gconnect_open_direct(text) from public, anon;
grant execute on function public.gconnect_open_direct(text) to authenticated;

-- Text send endpoint with membership, sender and idempotency checks.
create or replace function public.gconnect_send_text(
  target_conversation uuid, message_text text, request_nonce uuid,
  reply_message uuid default null
) returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare me uuid := auth.uid(); new_message uuid;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if length(trim(coalesce(message_text,'')))=0 or length(message_text)>10000 then
    raise exception 'متن پیام معتبر نیست';
  end if;
  if not public.gconnect_is_member(target_conversation) then raise exception 'دسترسی به گفتگو ندارید'; end if;
  if reply_message is not null and not exists(
    select 1 from public.gconnect_messages m where m.id=reply_message and m.conversation_id=target_conversation
  ) then raise exception 'پیام پاسخ معتبر نیست'; end if;
  insert into public.gconnect_messages(conversation_id,sender_id,client_nonce,body,message_type,reply_to_id)
  values(target_conversation,me,request_nonce,trim(message_text),'text',reply_message)
  on conflict(sender_id,client_nonce) do update set client_nonce=excluded.client_nonce
  returning id into new_message;
  update public.gconnect_conversations set updated_at=now() where id=target_conversation;
  return new_message;
end;
$$;
revoke all on function public.gconnect_send_text(uuid,text,uuid,uuid) from public, anon;
grant execute on function public.gconnect_send_text(uuid,text,uuid,uuid) to authenticated;

-- A member can only read their own inbox entries and messages in conversations they belong to.
create or replace function public.gconnect_list_inbox()
returns table(conversation_id uuid, kind text, title text, description text, updated_at timestamptz)
language sql stable security invoker set search_path = public, auth, pg_temp
as $$
  select c.id,c.kind,coalesce(c.title,(
      select p.display_name from public.gconnect_conversation_members other_m
      join public.gconnect_profiles p on p.id=other_m.user_id
      where other_m.conversation_id=c.id and other_m.user_id<>(select auth.uid()) limit 1
    )),c.description,c.updated_at
  from public.gconnect_conversations c
  join public.gconnect_conversation_members m on m.conversation_id=c.id
  where m.user_id=(select auth.uid())
  order by c.updated_at desc;
$$;
revoke all on function public.gconnect_list_inbox() from public, anon;
grant execute on function public.gconnect_list_inbox() to authenticated;



-- Prevent clients from self-joining arbitrary private conversations or
-- creating orphan conversations through direct table writes.
drop policy if exists "gconnect conversations creator insert" on public.gconnect_conversations;
drop policy if exists "gconnect members self join" on public.gconnect_conversation_members;

create or replace function public.gconnect_create_group(group_title text, group_description text default '')
returns uuid
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $$
declare me uuid := auth.uid(); new_id uuid;
begin
  if me is null then raise exception 'Authentication required'; end if;
  if length(trim(coalesce(group_title,''))) not between 1 and 80 then
    raise exception 'نام گروه باید بین ۱ تا ۸۰ نویسه باشد';
  end if;
  insert into public.gconnect_conversations(kind,title,description,created_by)
  values('group',trim(group_title),left(coalesce(group_description,''),500),me)
  returning id into new_id;
  insert into public.gconnect_conversation_members(conversation_id,user_id,role)
  values(new_id,me,'owner');
  return new_id;
end;
$$;
revoke all on function public.gconnect_create_group(text,text) from public, anon;
grant execute on function public.gconnect_create_group(text,text) to authenticated;


-- Group invitation lifecycle, scoped to GConnect and managed by group admins.
create table if not exists public.gconnect_conversation_invites (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.gconnect_conversations(id) on delete cascade,
  code text not null unique,
  created_by uuid not null references public.gconnect_profiles(id),
  expires_at timestamptz not null,
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);
alter table public.gconnect_conversation_invites enable row level security;
drop policy if exists "gconnect invites admin read" on public.gconnect_conversation_invites;
create policy "gconnect invites admin read" on public.gconnect_conversation_invites
for select to authenticated using (
  exists(select 1 from public.gconnect_conversation_members m
    where m.conversation_id=gconnect_conversation_invites.conversation_id
      and m.user_id=(select auth.uid()) and m.role in ('owner','admin'))
);

create or replace function public.gconnect_create_conversation_invite(target_conversation uuid, valid_hours integer default 168)
returns text language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); token text;
begin
 if me is null then raise exception 'Authentication required'; end if;
 if not exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=target_conversation and m.user_id=me and m.role in ('owner','admin')) then
   raise exception 'فقط مدیر گروه می‌تواند دعوت بسازد';
 end if;
 if not exists(select 1 from public.gconnect_conversations c where c.id=target_conversation and c.kind in ('group','community')) then
   raise exception 'این گفتگو قابلیت دعوت گروهی ندارد';
 end if;
 token:=upper(substr(encode(gen_random_bytes(8),'hex'),1,12));
 insert into public.gconnect_conversation_invites(conversation_id,code,created_by,expires_at)
 values(target_conversation,token,me,now()+make_interval(hours=>greatest(1,least(valid_hours,720))));
 return token;
end $$;
revoke all on function public.gconnect_create_conversation_invite(uuid,integer) from public,anon;
grant execute on function public.gconnect_create_conversation_invite(uuid,integer) to authenticated;

create or replace function public.gconnect_revoke_conversation_invites(target_conversation uuid)
returns integer language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); changed integer;
begin
 if me is null then raise exception 'Authentication required'; end if;
 if not exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=target_conversation and m.user_id=me and m.role in ('owner','admin')) then
   raise exception 'اجازه لغو دعوت‌ها را نداری';
 end if;
 update public.gconnect_conversation_invites set revoked_at=now()
 where conversation_id=target_conversation and revoked_at is null;
 get diagnostics changed=row_count;
 return changed;
end $$;
revoke all on function public.gconnect_revoke_conversation_invites(uuid) from public,anon;
grant execute on function public.gconnect_revoke_conversation_invites(uuid) to authenticated;

create or replace function public.gconnect_join_conversation_by_invite(invite_code text)
returns uuid language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); invite_row public.gconnect_conversation_invites%rowtype;
begin
 if me is null then raise exception 'Authentication required'; end if;
 select * into invite_row from public.gconnect_conversation_invites
 where code=upper(trim(invite_code)) and revoked_at is null and expires_at>now();
 if invite_row.id is null then raise exception 'کد دعوت نامعتبر یا منقضی شده است'; end if;
 if exists(select 1 from public.gconnect_blocked_users b join public.gconnect_conversation_members m
   on m.user_id=b.owner_id where m.conversation_id=invite_row.conversation_id and b.blocked_id=me) then
   raise exception 'امکان پیوستن به این گروه وجود ندارد';
 end if;
 insert into public.gconnect_conversation_members(conversation_id,user_id,role)
 values(invite_row.conversation_id,me,'member') on conflict do nothing;
 return invite_row.conversation_id;
end $$;
revoke all on function public.gconnect_join_conversation_by_invite(text) from public,anon;
grant execute on function public.gconnect_join_conversation_by_invite(text) to authenticated;


-- Per-user conversation preferences and moderation restrictions.
alter table public.gconnect_profiles
  add column if not exists presence text not null default 'offline'
    check (presence in ('online','offline')),
  add column if not exists last_seen_at timestamptz;

create table if not exists public.gconnect_conversation_preferences (
  conversation_id uuid not null references public.gconnect_conversations(id) on delete cascade,
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  is_favorite boolean not null default false,
  is_muted boolean not null default false,
  hidden_at timestamptz,
  theme_key text not null default 'default',
  updated_at timestamptz not null default now(),
  primary key(conversation_id,user_id)
);
alter table public.gconnect_conversation_preferences enable row level security;
drop policy if exists "gconnect conversation preferences own" on public.gconnect_conversation_preferences;
create policy "gconnect conversation preferences own" on public.gconnect_conversation_preferences
for all to authenticated using(user_id=(select auth.uid()))
with check(user_id=(select auth.uid()) and public.gconnect_is_member(conversation_id));

create table if not exists public.gconnect_member_restrictions (
  conversation_id uuid not null references public.gconnect_conversations(id) on delete cascade,
  user_id uuid not null references public.gconnect_profiles(id) on delete cascade,
  restricted_by uuid not null references public.gconnect_profiles(id),
  can_send_messages boolean not null default true,
  can_send_media boolean not null default true,
  can_send_files boolean not null default true,
  can_send_links boolean not null default true,
  updated_at timestamptz not null default now(),
  primary key(conversation_id,user_id)
);
alter table public.gconnect_member_restrictions enable row level security;
drop policy if exists "gconnect restrictions members read" on public.gconnect_member_restrictions;
create policy "gconnect restrictions members read" on public.gconnect_member_restrictions
for select to authenticated using(public.gconnect_is_member(conversation_id));
drop policy if exists "gconnect restrictions admins manage" on public.gconnect_member_restrictions;
create policy "gconnect restrictions admins manage" on public.gconnect_member_restrictions
for all to authenticated using(exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=gconnect_member_restrictions.conversation_id and m.user_id=(select auth.uid()) and m.role in ('owner','admin')))
with check(exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=gconnect_member_restrictions.conversation_id and m.user_id=(select auth.uid()) and m.role in ('owner','admin')) and restricted_by=(select auth.uid()));

-- Storage bucket dedicated to GConnect; never reuse or mutate the legacy ZIRULI bucket.
insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values('gconnect-media','gconnect-media',false,20971520,
 array['image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm','audio/mpeg','audio/mp4','audio/ogg','audio/webm','application/pdf','text/plain','application/zip','application/octet-stream'])
on conflict(id) do nothing;

drop policy if exists "gconnect media member read" on storage.objects;
create policy "gconnect media member read" on storage.objects for select to authenticated
using(bucket_id='gconnect-media' and exists(
 select 1 from public.gconnect_conversation_members m
 where m.conversation_id=(split_part(name,'/',1))::uuid and m.user_id=(select auth.uid())
));
drop policy if exists "gconnect media member upload" on storage.objects;
create policy "gconnect media member upload" on storage.objects for insert to authenticated
with check(bucket_id='gconnect-media' and exists(
 select 1 from public.gconnect_conversation_members m
 where m.conversation_id=(split_part(name,'/',1))::uuid and m.user_id=(select auth.uid())
));


-- Group membership moderation RPCs. Banned members are excluded from membership checks.
alter table public.gconnect_conversation_members add column if not exists banned_at timestamptz;
create or replace function public.gconnect_is_member(target_conversation uuid)
returns boolean language sql stable security invoker set search_path=public,pg_temp as $$
 select exists(select 1 from public.gconnect_conversation_members m
 where m.conversation_id=target_conversation and m.user_id=(select auth.uid()) and m.banned_at is null)
$$;

create or replace function public.gconnect_manage_group_member(target_conversation uuid,target_user uuid,action_key text)
returns boolean language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); actor_role text; target_role text;
begin
 if me is null then raise exception 'Authentication required'; end if;
 select role into actor_role from public.gconnect_conversation_members where conversation_id=target_conversation and user_id=me and banned_at is null;
 if actor_role not in ('owner','admin') then raise exception 'اجازه مدیریت اعضا را نداری'; end if;
 select role into target_role from public.gconnect_conversation_members where conversation_id=target_conversation and user_id=target_user;
 if target_role is null then raise exception 'عضو پیدا نشد'; end if;
 if target_role='owner' then raise exception 'مدیر اصلی قابل تغییر نیست'; end if;
 if actor_role='admin' and target_role='admin' then raise exception 'مدیر گروه فقط می‌تواند اعضای عادی را مدیریت کند'; end if;
 if action_key='promote_admin' then update public.gconnect_conversation_members set role='admin' where conversation_id=target_conversation and user_id=target_user;
 elsif action_key='demote_admin' then update public.gconnect_conversation_members set role='member' where conversation_id=target_conversation and user_id=target_user;
 elsif action_key='remove_member' then delete from public.gconnect_conversation_members where conversation_id=target_conversation and user_id=target_user;
 elsif action_key='ban_member' then update public.gconnect_conversation_members set banned_at=now() where conversation_id=target_conversation and user_id=target_user;
 elsif action_key='unban_member' then update public.gconnect_conversation_members set banned_at=null where conversation_id=target_conversation and user_id=target_user;
 else raise exception 'عملیات نامعتبر است'; end if;
 return true;
end $$;
revoke all on function public.gconnect_manage_group_member(uuid,uuid,text) from public,anon;
grant execute on function public.gconnect_manage_group_member(uuid,uuid,text) to authenticated;

create or replace function public.gconnect_leave_group(target_conversation uuid)
returns boolean language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); role_now text;
begin
 if me is null then raise exception 'Authentication required'; end if;
 select role into role_now from public.gconnect_conversation_members where conversation_id=target_conversation and user_id=me;
 if role_now is null then return true; end if;
 if role_now='owner' then raise exception 'مدیر اصلی باید ابتدا مالکیت گروه را منتقل کند'; end if;
 delete from public.gconnect_conversation_members where conversation_id=target_conversation and user_id=me;
 return true;
end $$;
revoke all on function public.gconnect_leave_group(uuid) from public,anon;
grant execute on function public.gconnect_leave_group(uuid) to authenticated;


-- Atomic attachment message registration after the object upload succeeds.
create or replace function public.gconnect_register_attachment(
 target_conversation uuid, display_file_name text, object_path text,
 file_mime_type text, file_byte_size bigint, attachment_type text,
 request_nonce uuid
) returns uuid language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); new_id uuid; normalized_type text;
begin
 if me is null then raise exception 'Authentication required'; end if;
 if not public.gconnect_is_member(target_conversation) then raise exception 'دسترسی به گفتگو ندارید'; end if;
 if file_byte_size<=0 or file_byte_size>20971520 then raise exception 'حجم فایل نامعتبر است'; end if;
 if object_path not like target_conversation::text||'/'||me::text||'/%' then raise exception 'مسیر فایل نامعتبر است'; end if;
 if file_mime_type not in ('image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm','audio/mpeg','audio/mp4','audio/ogg','audio/webm','application/pdf','text/plain','application/zip','application/octet-stream') then raise exception 'نوع فایل پشتیبانی نمی‌شود'; end if;
 normalized_type:=case when attachment_type in ('image','video','audio','voice') then attachment_type else 'document' end;
 insert into public.gconnect_messages(conversation_id,sender_id,client_nonce,body,message_type)
 values(target_conversation,me,request_nonce,left(display_file_name,120),normalized_type)
 on conflict(sender_id,client_nonce) do update set client_nonce=excluded.client_nonce
 returning id into new_id;
 insert into public.gconnect_attachments(message_id,owner_id,storage_path,mime_type,byte_size)
 values(new_id,me,object_path,file_mime_type,file_byte_size)
 on conflict(storage_path) do nothing;
 update public.gconnect_conversations set updated_at=now() where id=target_conversation;
 return new_id;
end $$;
revoke all on function public.gconnect_register_attachment(uuid,text,text,text,bigint,text,uuid) from public,anon;
grant execute on function public.gconnect_register_attachment(uuid,text,text,text,bigint,text,uuid) to authenticated;


create or replace function public.gconnect_forward_text(source_message uuid,target_conversation uuid,request_nonce uuid)
returns uuid language plpgsql security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid(); source_row public.gconnect_messages%rowtype; new_id uuid;
begin
 if me is null then raise exception 'Authentication required'; end if;
 if not public.gconnect_is_member(target_conversation) then raise exception 'دسترسی به مقصد ندارید'; end if;
 select * into source_row from public.gconnect_messages where id=source_message and public.gconnect_is_member(conversation_id);
 if source_row.id is null or source_row.deleted_at is not null then raise exception 'پیام اصلی در دسترس نیست'; end if;
 if source_row.message_type<>'text' then raise exception 'فوروارد رسانه در این مرحله پشتیبانی نمی‌شود'; end if;
 insert into public.gconnect_messages(conversation_id,sender_id,client_nonce,body,message_type,forwarded_from_id)
 values(target_conversation,me,request_nonce,source_row.body,'text',source_row.id)
 on conflict(sender_id,client_nonce) do update set client_nonce=excluded.client_nonce
 returning id into new_id;
 update public.gconnect_conversations set updated_at=now() where id=target_conversation;
 return new_id;
end $$;
revoke all on function public.gconnect_forward_text(uuid,uuid,uuid) from public,anon;
grant execute on function public.gconnect_forward_text(uuid,uuid,uuid) to authenticated;


-- Explicit PostgREST grants and policies for newly added GConnect features.
grant update(presence,last_seen_at) on public.gconnect_profiles to authenticated;
grant update(title,description,avatar_path,updated_at) on public.gconnect_conversations to authenticated;
drop policy if exists "gconnect conversations admin update" on public.gconnect_conversations;
create policy "gconnect conversations admin update" on public.gconnect_conversations
for update to authenticated using(exists(
 select 1 from public.gconnect_conversation_members m where m.conversation_id=id and m.user_id=(select auth.uid()) and m.role in ('owner','admin') and m.banned_at is null
)) with check(exists(
 select 1 from public.gconnect_conversation_members m where m.conversation_id=id and m.user_id=(select auth.uid()) and m.role in ('owner','admin') and m.banned_at is null
));
grant select,insert,update,delete on public.gconnect_conversation_preferences to authenticated;
grant select,insert,update on public.gconnect_member_restrictions to authenticated;
grant select on public.gconnect_conversation_invites to authenticated;


-- Enable realtime changes for GConnect messages without changing legacy tables.
do $$
begin
 if exists(select 1 from pg_publication where pubname='supabase_realtime')
    and not exists(select 1 from pg_publication_tables where pubname='supabase_realtime' and schemaname='public' and tablename='gconnect_messages') then
   alter publication supabase_realtime add table public.gconnect_messages;
 end if;
end $$;


-- GConnect call signaling metadata and report/privacy settings.
alter table public.gconnect_calls
 add column if not exists caller_id uuid references public.gconnect_profiles(id),
 add column if not exists callee_id uuid references public.gconnect_profiles(id),
 add column if not exists offer jsonb,
 add column if not exists answer jsonb,
 add column if not exists accepted_at timestamptz;
alter table public.gconnect_calls drop constraint if exists gconnect_calls_call_type_check;
alter table public.gconnect_calls add constraint gconnect_calls_call_type_check check(call_type in ('voice','audio','video'));
alter table public.gconnect_calls drop constraint if exists gconnect_calls_status_check;
alter table public.gconnect_calls add constraint gconnect_calls_status_check check(status in ('ringing','active','accepted','ended','missed','rejected','failed'));

create table if not exists public.gconnect_call_ice_candidates (
 id uuid primary key default gen_random_uuid(),
 call_id uuid not null references public.gconnect_calls(id) on delete cascade,
 sender_id uuid not null references public.gconnect_profiles(id),
 candidate jsonb not null,
 created_at timestamptz not null default now()
);
alter table public.gconnect_call_ice_candidates enable row level security;
drop policy if exists "gconnect ice participants" on public.gconnect_call_ice_candidates;
create policy "gconnect ice participants" on public.gconnect_call_ice_candidates
for select to authenticated using(exists(select 1 from public.gconnect_calls c where c.id=call_id and public.gconnect_is_member(c.conversation_id)));
drop policy if exists "gconnect ice sender insert" on public.gconnect_call_ice_candidates;
create policy "gconnect ice sender insert" on public.gconnect_call_ice_candidates
for insert to authenticated with check(sender_id=(select auth.uid()) and exists(select 1 from public.gconnect_calls c where c.id=call_id and public.gconnect_is_member(c.conversation_id)));
grant select,insert on public.gconnect_call_ice_candidates to authenticated;
grant update on public.gconnect_calls to authenticated;
drop policy if exists "gconnect calls participant update" on public.gconnect_calls;
create policy "gconnect calls participant update" on public.gconnect_calls
for update to authenticated using(
 started_by=(select auth.uid()) or exists(select 1 from public.gconnect_call_participants p where p.call_id=id and p.user_id=(select auth.uid()))
 or exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=gconnect_calls.conversation_id and m.user_id=(select auth.uid()) and m.banned_at is null)
) with check(
 started_by=(select auth.uid()) or exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=gconnect_calls.conversation_id and m.user_id=(select auth.uid()) and m.banned_at is null)
);
grant select,insert,update on public.gconnect_calls, public.gconnect_call_participants to authenticated;

alter table public.gconnect_user_settings
 add column if not exists notifications_enabled boolean not null default true,
 add column if not exists show_message_preview boolean not null default false,
 add column if not exists lock_screen_notifications boolean not null default true;

create table if not exists public.gconnect_user_reports (
 id uuid primary key default gen_random_uuid(),
 reporter_id uuid not null references public.gconnect_profiles(id),
 reported_user_id uuid references public.gconnect_profiles(id),
 conversation_id uuid references public.gconnect_conversations(id),
 message_id uuid references public.gconnect_messages(id),
 reason text not null check(length(reason) between 3 and 1000),
 status text not null default 'pending' check(status in ('pending','reviewing','resolved','dismissed')),
 created_at timestamptz not null default now()
);
alter table public.gconnect_user_reports enable row level security;
drop policy if exists "gconnect report own insert" on public.gconnect_user_reports;
create policy "gconnect report own insert" on public.gconnect_user_reports for insert to authenticated with check(reporter_id=(select auth.uid()));
grant insert,select on public.gconnect_user_reports to authenticated;

-- Private storage supports conversation objects and each user's own profile assets.
drop policy if exists "gconnect media member read" on storage.objects;
create policy "gconnect media member read" on storage.objects for select to authenticated
using(bucket_id='gconnect-media' and (
 (split_part(name,'/',1)='profiles' and split_part(name,'/',2)=(select auth.uid())::text)
 or (split_part(name,'/',1)<>'profiles' and exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=(split_part(name,'/',1))::uuid and m.user_id=(select auth.uid()) and m.banned_at is null))
));
drop policy if exists "gconnect media member upload" on storage.objects;
create policy "gconnect media member upload" on storage.objects for insert to authenticated
with check(bucket_id='gconnect-media' and (
 (split_part(name,'/',1)='profiles' and split_part(name,'/',2)=(select auth.uid())::text)
 or (split_part(name,'/',1)<>'profiles' and exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=(split_part(name,'/',1))::uuid and m.user_id=(select auth.uid()) and m.banned_at is null))
));
drop policy if exists "gconnect media owner delete" on storage.objects;
create policy "gconnect media owner delete" on storage.objects for delete to authenticated
using(bucket_id='gconnect-media' and (split_part(name,'/',2)=(select auth.uid())::text or exists(select 1 from public.gconnect_conversation_members m where m.conversation_id=(split_part(name,'/',1))::uuid and m.user_id=(select auth.uid()) and m.role in ('owner','admin'))));


-- Make membership checks SECURITY DEFINER to avoid recursive RLS evaluation
-- when membership is referenced by policies on messages/conversations/members.
create or replace function public.gconnect_is_member(target_conversation uuid)
returns boolean
language sql stable security definer
set search_path=public,auth,pg_temp
as $$
 select exists(select 1 from public.gconnect_conversation_members m
 where m.conversation_id=target_conversation and m.user_id=(select auth.uid()) and m.banned_at is null)
$$;
revoke all on function public.gconnect_is_member(uuid) from public,anon;
grant execute on function public.gconnect_is_member(uuid) to authenticated;

drop policy if exists "gconnect call participants self insert" on public.gconnect_call_participants;
create policy "gconnect call participants self insert" on public.gconnect_call_participants
for insert to authenticated with check(user_id=(select auth.uid()) and exists(
 select 1 from public.gconnect_calls c where c.id=call_id and public.gconnect_is_member(c.conversation_id)
));


-- A caller can only originate a call as themselves and address a real conversation member.
drop policy if exists "gconnect calls participant insert" on public.gconnect_calls;
create policy "gconnect calls participant insert" on public.gconnect_calls
for insert to authenticated with check(
 started_by=(select auth.uid())
 and caller_id=(select auth.uid())
 and callee_id is not null
 and callee_id<>(select auth.uid())
 and public.gconnect_is_member(conversation_id)
 and exists(select 1 from public.gconnect_conversation_members target_member
   where target_member.conversation_id=gconnect_calls.conversation_id
     and target_member.user_id=gconnect_calls.callee_id
     and target_member.banned_at is null)
);


-- Receipt writes must refer to a message in a conversation the caller belongs to.
-- This prevents authenticated users from creating delivery/read receipts against
-- arbitrary message UUIDs outside their conversations.
drop policy if exists "gconnect receipts participant" on public.gconnect_message_receipts;
create policy "gconnect receipts participant" on public.gconnect_message_receipts
for all to authenticated
using (
  user_id=(select auth.uid())
  or exists(
    select 1 from public.gconnect_messages m
    where m.id=message_id and m.sender_id=(select auth.uid())
  )
)
with check (
  user_id=(select auth.uid())
  and exists(
    select 1 from public.gconnect_messages m
    where m.id=message_id and public.gconnect_is_member(m.conversation_id)
  )
);


-- Realtime updates for delivered/read ticks and message reactions.
do $$
declare t text;
begin
 if exists(select 1 from pg_publication where pubname='supabase_realtime') then
  foreach t in array array['gconnect_message_receipts','gconnect_message_reactions'] loop
   if not exists(select 1 from pg_publication_tables where pubname='supabase_realtime' and schemaname='public' and tablename=t) then
    execute format('alter publication supabase_realtime add table public.%I',t);
   end if;
  end loop;
 end if;
end $$;


-- Public profile discovery must not expose raw online/last-seen timestamps.
-- Presence visibility needs a privacy-aware read path; until that is implemented,
-- only non-sensitive profile columns are readable by ordinary authenticated clients.
revoke select on public.gconnect_profiles from authenticated;
grant select(id,public_id,display_name,username,avatar_path,about,created_at,updated_at)
on public.gconnect_profiles to authenticated;


-- Return conversation member profiles through a privacy-aware server function.
-- Ordinary profile discovery never receives avatar paths or presence timestamps.
create or replace function public.gconnect_get_conversation_profiles(target_conversation uuid)
returns table(
 user_id uuid, username text, display_name text, avatar_path text, about text,
 presence text, last_seen_at timestamptz, role text, banned_at timestamptz
)
language plpgsql stable security definer set search_path=public,auth,pg_temp as $$
declare me uuid:=auth.uid();
begin
 if me is null then raise exception 'Authentication required'; end if;
 if not public.gconnect_is_member(target_conversation) then raise exception 'دسترسی به گفتگو ندارید'; end if;
 return query
 select p.id,p.username,p.display_name,
   case when p.id=me or coalesce(s.photo_visibility,'everyone')='everyone'
     or (coalesce(s.photo_visibility,'everyone')='contacts' and exists(
       select 1 from public.gconnect_contacts c where c.owner_id=p.id and c.contact_id=me
     )) then p.avatar_path else null end,
   p.about,
   case when p.id=me or coalesce(s.online_visibility,'everyone')='everyone'
     or (coalesce(s.online_visibility,'everyone')='contacts' and exists(
       select 1 from public.gconnect_contacts c where c.owner_id=p.id and c.contact_id=me
     )) then p.presence else null end,
   case when p.id=me or coalesce(s.last_seen_visibility,'everyone')='everyone'
     or (coalesce(s.last_seen_visibility,'everyone')='contacts' and exists(
       select 1 from public.gconnect_contacts c where c.owner_id=p.id and c.contact_id=me
     )) then p.last_seen_at else null end,
   m.role,m.banned_at
 from public.gconnect_conversation_members m
 join public.gconnect_profiles p on p.id=m.user_id
 left join public.gconnect_user_settings s on s.user_id=p.id
 where m.conversation_id=target_conversation
 order by m.joined_at asc;
end $$;
revoke all on function public.gconnect_get_conversation_profiles(uuid) from public,anon;
grant execute on function public.gconnect_get_conversation_profiles(uuid) to authenticated;

revoke select on public.gconnect_profiles from authenticated;
grant select(id,public_id,display_name,username,about,created_at,updated_at)
on public.gconnect_profiles to authenticated;


-- Signed avatar reads follow the same privacy rule as the conversation profile RPC.
drop policy if exists "gconnect media member read" on storage.objects;
create policy "gconnect media member read" on storage.objects for select to authenticated
using(bucket_id='gconnect-media' and (
  (
    split_part(name,'/',1)='profiles'
    and split_part(name,'/',2) ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
    and (
      split_part(name,'/',2)=(select auth.uid())::text
      or exists(
        select 1 from public.gconnect_profiles p
        left join public.gconnect_user_settings s on s.user_id=p.id
        where p.id=split_part(name,'/',2)::uuid
          and (
            coalesce(s.photo_visibility,'everyone')='everyone'
            or (coalesce(s.photo_visibility,'everyone')='contacts' and exists(
              select 1 from public.gconnect_contacts c
              where c.owner_id=p.id and c.contact_id=(select auth.uid())
            ))
          )
      )
    )
  )
  or (
    split_part(name,'/',1)<>'profiles'
    and exists(
      select 1 from public.gconnect_conversation_members m
      where m.conversation_id=(split_part(name,'/',1))::uuid
        and m.user_id=(select auth.uid()) and m.banned_at is null
    )
  )
));


-- Remove broad default table-level privileges that would defeat column-level grants.
-- All message creation and membership changes go through validated SECURITY DEFINER RPCs.
revoke insert,update,delete on public.gconnect_conversations from authenticated;
grant select on public.gconnect_conversations to authenticated;
revoke insert,update,delete on public.gconnect_conversation_members from authenticated;
grant select on public.gconnect_conversation_members to authenticated;

revoke insert,update on public.gconnect_messages from authenticated;
grant select,update(body,edited_at,deleted_at) on public.gconnect_messages to authenticated;

revoke update on public.gconnect_profiles from authenticated;
grant update(display_name,username,avatar_path,about,updated_at,presence,last_seen_at)
on public.gconnect_profiles to authenticated;

revoke update on public.gconnect_conversations from authenticated;
grant update(title,description,avatar_path,updated_at)
on public.gconnect_conversations to authenticated;

revoke update on public.gconnect_calls from authenticated;
grant update(status,answer,accepted_at,ended_at) on public.gconnect_calls to authenticated;

revoke insert,update on public.gconnect_attachments from authenticated;
grant select,delete on public.gconnect_attachments to authenticated;


-- Receipts are writable/deletable only by the receiving account; message senders
-- may read receipts for their own messages but cannot forge or erase them.
drop policy if exists "gconnect receipts participant" on public.gconnect_message_receipts;
create policy "gconnect receipts read" on public.gconnect_message_receipts
for select to authenticated using(
 user_id=(select auth.uid())
 or exists(select 1 from public.gconnect_messages m where m.id=message_id and m.sender_id=(select auth.uid()))
);
create policy "gconnect receipts insert own" on public.gconnect_message_receipts
for insert to authenticated with check(
 user_id=(select auth.uid())
 and exists(select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id))
);
create policy "gconnect receipts update own" on public.gconnect_message_receipts
for update to authenticated using(user_id=(select auth.uid()))
with check(user_id=(select auth.uid()) and exists(
 select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id)
));
create policy "gconnect receipts delete own" on public.gconnect_message_receipts
for delete to authenticated using(user_id=(select auth.uid()));

-- A conversation member can read reactions, but only the author can change
-- or remove their own reaction.
drop policy if exists "gconnect reactions member" on public.gconnect_message_reactions;
create policy "gconnect reactions read" on public.gconnect_message_reactions
for select to authenticated using(exists(
 select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id)
));
create policy "gconnect reactions insert own" on public.gconnect_message_reactions
for insert to authenticated with check(user_id=(select auth.uid()) and exists(
 select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id)
));
create policy "gconnect reactions update own" on public.gconnect_message_reactions
for update to authenticated using(user_id=(select auth.uid()))
with check(user_id=(select auth.uid()) and exists(
 select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id)
));
create policy "gconnect reactions delete own" on public.gconnect_message_reactions
for delete to authenticated using(user_id=(select auth.uid()));

-- Attachment metadata is readable by conversation members, inserted by the
-- message author through the registration RPC, and removable only by its owner.
drop policy if exists "gconnect attachments participant" on public.gconnect_attachments;
create policy "gconnect attachments member read" on public.gconnect_attachments
for select to authenticated using(owner_id=(select auth.uid()) or exists(
 select 1 from public.gconnect_messages m where m.id=message_id and public.gconnect_is_member(m.conversation_id)
));
create policy "gconnect attachments owner insert" on public.gconnect_attachments
for insert to authenticated with check(owner_id=(select auth.uid()) and exists(
 select 1 from public.gconnect_messages m where m.id=message_id and m.sender_id=(select auth.uid())
));
create policy "gconnect attachments owner delete" on public.gconnect_attachments
for delete to authenticated using(owner_id=(select auth.uid()));


-- Reset inherited/default grants on every GConnect table. RLS does not protect
-- against TRUNCATE, so authenticated clients receive only the operations they use.
revoke all privileges on table
 public.gconnect_profiles, public.gconnect_user_settings, public.gconnect_devices,
 public.gconnect_contacts, public.gconnect_blocked_users, public.gconnect_conversations,
 public.gconnect_conversation_members, public.gconnect_messages, public.gconnect_message_receipts,
 public.gconnect_message_reactions, public.gconnect_attachments, public.gconnect_calls,
 public.gconnect_call_participants, public.gconnect_conversation_invites,
 public.gconnect_conversation_preferences, public.gconnect_member_restrictions,
 public.gconnect_call_ice_candidates, public.gconnect_user_reports
from anon, authenticated;

grant select(id,public_id,display_name,username,about,created_at,updated_at)
on public.gconnect_profiles to authenticated;
grant update(display_name,username,avatar_path,about,updated_at,presence,last_seen_at)
on public.gconnect_profiles to authenticated;

grant select,insert,update,delete on public.gconnect_user_settings to authenticated;
grant select,insert,update,delete on public.gconnect_devices to authenticated;
grant select,insert,update,delete on public.gconnect_contacts to authenticated;
grant select,insert,delete on public.gconnect_blocked_users to authenticated;

grant select on public.gconnect_conversations to authenticated;
grant update(title,description,avatar_path,updated_at) on public.gconnect_conversations to authenticated;
grant select on public.gconnect_conversation_members to authenticated;

grant select on public.gconnect_messages to authenticated;
grant update(body,edited_at,deleted_at) on public.gconnect_messages to authenticated;
grant select,insert,update,delete on public.gconnect_message_receipts to authenticated;
grant select,insert,update,delete on public.gconnect_message_reactions to authenticated;
grant select,delete on public.gconnect_attachments to authenticated;

grant select,insert on public.gconnect_calls to authenticated;
grant update(status,answer,accepted_at,ended_at) on public.gconnect_calls to authenticated;
grant select,insert on public.gconnect_call_participants to authenticated;
grant select,insert on public.gconnect_call_ice_candidates to authenticated;

grant select on public.gconnect_conversation_invites to authenticated;
grant select,insert,update,delete on public.gconnect_conversation_preferences to authenticated;
grant select,insert,update on public.gconnect_member_restrictions to authenticated;
grant insert on public.gconnect_user_reports to authenticated;


-- Include group avatar path in the member-scoped inbox response.
drop function if exists public.gconnect_list_inbox();
create function public.gconnect_list_inbox()
returns table(
 conversation_id uuid, kind text, title text, description text,
 updated_at timestamptz, avatar_path text
)
language sql stable security invoker set search_path=public,auth,pg_temp as $$
 select c.id,c.kind,coalesce(c.title,(
   select p.display_name from public.gconnect_conversation_members other_m
   join public.gconnect_profiles p on p.id=other_m.user_id
   where other_m.conversation_id=c.id and other_m.user_id<>(select auth.uid()) limit 1
 )),c.description,c.updated_at,c.avatar_path
 from public.gconnect_conversations c
 join public.gconnect_conversation_members m on m.conversation_id=c.id
 where m.user_id=(select auth.uid())
 order by c.updated_at desc;
$$;
revoke all on function public.gconnect_list_inbox() from public,anon;
grant execute on function public.gconnect_list_inbox() to authenticated;

 
-- Only the two actual call participants may change call signaling state.
-- Being a member of the surrounding conversation is not sufficient.
drop policy if exists "gconnect calls participant update" on public.gconnect_calls;
create policy "gconnect calls participant update" on public.gconnect_calls
for update to authenticated
using(caller_id=(select auth.uid()) or callee_id=(select auth.uid()))
with check(caller_id=(select auth.uid()) or callee_id=(select auth.uid()));


-- ICE candidates are visible and writable only by the two participants of that call.
-- Conversation membership alone must not expose call network metadata or allow injection.
drop policy if exists "gconnect ice participants" on public.gconnect_call_ice_candidates;
create policy "gconnect ice participants" on public.gconnect_call_ice_candidates
for select to authenticated
using(exists(
 select 1 from public.gconnect_calls c
 where c.id=call_id and (c.caller_id=(select auth.uid()) or c.callee_id=(select auth.uid()))
));
drop policy if exists "gconnect ice sender insert" on public.gconnect_call_ice_candidates;
create policy "gconnect ice sender insert" on public.gconnect_call_ice_candidates
for insert to authenticated
with check(
 sender_id=(select auth.uid()) and exists(
  select 1 from public.gconnect_calls c
  where c.id=call_id and (c.caller_id=(select auth.uid()) or c.callee_id=(select auth.uid()))
 )
);


-- Call offers and answers are private to the two call participants.
drop policy if exists "gconnect calls member read" on public.gconnect_calls;
drop policy if exists "gconnect calls participant read" on public.gconnect_calls;
create policy "gconnect calls participant read" on public.gconnect_calls
for select to authenticated
using(caller_id=(select auth.uid()) or callee_id=(select auth.uid()));
