create table if not exists public.ziruli_calls (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  caller_id uuid not null references auth.users(id) on delete cascade,
  callee_id uuid not null references auth.users(id) on delete cascade,
  call_type text not null check (call_type in ('audio','video')),
  status text not null default 'ringing' check (status in ('ringing','accepted','rejected','ended','missed')),
  offer jsonb not null,
  answer jsonb,
  created_at timestamptz not null default now(),
  accepted_at timestamptz,
  ended_at timestamptz,
  constraint ziruli_calls_distinct_users check (caller_id <> callee_id)
);
create index if not exists ziruli_calls_callee_status_created_idx on public.ziruli_calls(callee_id,status,created_at desc);
create index if not exists ziruli_calls_conversation_created_idx on public.ziruli_calls(conversation_id,created_at desc);
create table if not exists public.ziruli_call_ice_candidates (
  id uuid primary key default gen_random_uuid(),
  call_id uuid not null references public.ziruli_calls(id) on delete cascade,
  sender_id uuid not null references auth.users(id) on delete cascade,
  candidate jsonb not null,
  created_at timestamptz not null default now()
);
create index if not exists ziruli_call_ice_call_created_idx on public.ziruli_call_ice_candidates(call_id,created_at);
alter table public.ziruli_calls enable row level security;
alter table public.ziruli_call_ice_candidates enable row level security;
drop policy if exists ziruli_calls_participant_select on public.ziruli_calls;
create policy ziruli_calls_participant_select on public.ziruli_calls for select to authenticated
using (auth.uid() in (caller_id,callee_id));
drop policy if exists ziruli_calls_caller_insert on public.ziruli_calls;
create policy ziruli_calls_caller_insert on public.ziruli_calls for insert to authenticated
with check (
 caller_id = auth.uid()
 and exists (select 1 from public.conversation_members a where a.conversation_id=ziruli_calls.conversation_id and a.user_id=auth.uid())
 and exists (select 1 from public.conversation_members b where b.conversation_id=ziruli_calls.conversation_id and b.user_id=ziruli_calls.callee_id)
 and (select kind from public.conversations c where c.id=ziruli_calls.conversation_id) = 'direct'
);
drop policy if exists ziruli_calls_participant_update on public.ziruli_calls;
create policy ziruli_calls_participant_update on public.ziruli_calls for update to authenticated
using (auth.uid() in (caller_id,callee_id))
with check (auth.uid() in (caller_id,callee_id));
drop policy if exists ziruli_call_ice_participant_select on public.ziruli_call_ice_candidates;
create policy ziruli_call_ice_participant_select on public.ziruli_call_ice_candidates for select to authenticated
using (exists (select 1 from public.ziruli_calls c where c.id=call_id and auth.uid() in (c.caller_id,c.callee_id)));
drop policy if exists ziruli_call_ice_participant_insert on public.ziruli_call_ice_candidates;
create policy ziruli_call_ice_participant_insert on public.ziruli_call_ice_candidates for insert to authenticated
with check (sender_id=auth.uid() and exists (select 1 from public.ziruli_calls c where c.id=call_id and auth.uid() in (c.caller_id,c.callee_id)));
