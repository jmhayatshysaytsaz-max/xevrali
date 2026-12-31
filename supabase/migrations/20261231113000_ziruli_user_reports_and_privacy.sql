-- ZIRULI reports and privacy preferences.
-- Privacy is stored on the profile row and can only be changed by its owner.
alter table public.profiles
  add column if not exists privacy jsonb not null default
    '{"profile_photo":"everyone","last_seen":"everyone","online_status":"everyone"}'::jsonb;

create table if not exists public.user_reports (
  id uuid primary key default gen_random_uuid(),
  reporter_id uuid not null references auth.users(id) on delete cascade,
  reported_user_id uuid references auth.users(id) on delete set null,
  conversation_id uuid references public.conversations(id) on delete set null,
  message_id uuid references public.messages(id) on delete set null,
  reason text not null check (char_length(trim(reason)) between 3 and 1000),
  status text not null default 'open' check (status in ('open','reviewing','closed')),
  created_at timestamptz not null default now(),
  constraint user_reports_not_self check (reported_user_id is null or reported_user_id <> reporter_id)
);

create index if not exists user_reports_created_at_idx on public.user_reports(created_at desc);
create index if not exists user_reports_reporter_idx on public.user_reports(reporter_id, created_at desc);

alter table public.user_reports enable row level security;

drop policy if exists "ziruli users can submit reports" on public.user_reports;
create policy "ziruli users can submit reports"
  on public.user_reports for insert to authenticated
  with check (reporter_id = auth.uid());

drop policy if exists "ziruli users can view own submitted reports" on public.user_reports;
create policy "ziruli users can view own submitted reports"
  on public.user_reports for select to authenticated
  using (reporter_id = auth.uid());

-- Profile privacy preferences are owner-managed only.
drop policy if exists "ziruli profile owner can update privacy" on public.profiles;
create policy "ziruli profile owner can update privacy"
  on public.profiles for update to authenticated
  using (id = auth.uid())
  with check (id = auth.uid());

grant select, insert on public.user_reports to authenticated;
