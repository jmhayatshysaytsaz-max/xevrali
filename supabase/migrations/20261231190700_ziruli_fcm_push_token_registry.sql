create table if not exists public.ziruli_push_tokens (
  token text primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  platform text not null default 'android' check (platform = 'android'),
  device_id text,
  enabled boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists ziruli_push_tokens_user_enabled_idx on public.ziruli_push_tokens(user_id) where enabled;
alter table public.ziruli_push_tokens enable row level security;
drop policy if exists "users manage own push tokens" on public.ziruli_push_tokens;
create policy "users manage own push tokens" on public.ziruli_push_tokens for all to authenticated
using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));
grant select, insert, update, delete on public.ziruli_push_tokens to authenticated;
