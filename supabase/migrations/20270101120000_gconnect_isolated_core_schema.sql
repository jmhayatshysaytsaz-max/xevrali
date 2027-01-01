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

-- Allocate a collision-safe public ID on the server, never from the client.
create or replace function public.gconnect_generate_public_id()
returns trigger language plpgsql security definer set search_path = public, pg_temp as $$
declare candidate text;
begin
  if new.public_id is not null and new.public_id <> '00000000' then
    raise exception 'GConnect public ID is server generated';
  end if;
  for attempt in 1..100 loop
    candidate := lpad((floor(random() * 100000000))::bigint::text, 8, '0');
    begin
      insert into public.gconnect_profiles(id, public_id, display_name)
      values(new.id, candidate, coalesce(new.raw_user_meta_data->>'full_name',''))
      on conflict (id) do nothing;
      if found then
        new.public_id := candidate;
        return new;
      end if;
    exception when unique_violation then
      -- Retry only on a public-ID collision.
    end;
  end loop;
  raise exception 'Unable to allocate a unique GConnect ID';
end;
$$;

-- Profile creation is driven by the authenticated account lifecycle.
create or replace function public.gconnect_handle_new_user()
returns trigger language plpgsql security definer set search_path = public, pg_temp as $$
declare candidate text;
begin
  for attempt in 1..100 loop
    candidate := lpad((floor(random() * 100000000))::bigint::text, 8, '0');
    begin
      insert into public.gconnect_profiles(id,public_id,display_name)
      values(new.id,candidate,coalesce(new.raw_user_meta_data->>'full_name',''));
      insert into public.gconnect_user_settings(user_id) values(new.id);
      return new;
    exception when unique_violation then
      if exists(select 1 from public.gconnect_profiles where id=new.id) then
        return new;
      end if;
    end;
  end loop;
  raise exception 'Unable to allocate a unique GConnect ID';
end;
$$;

drop trigger if exists gconnect_on_auth_user_created on auth.users;
create trigger gconnect_on_auth_user_created
after insert on auth.users
for each row execute function public.gconnect_handle_new_user();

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
