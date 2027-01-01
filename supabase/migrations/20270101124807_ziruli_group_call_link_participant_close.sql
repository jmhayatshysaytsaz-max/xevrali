drop policy if exists ziruli_group_call_links_receiver_update on public.ziruli_group_call_links;
create policy ziruli_group_call_links_participant_update on public.ziruli_group_call_links
for update to authenticated
using (
  (caller_id=(select auth.uid()) or callee_id=(select auth.uid()))
  and exists (
    select 1 from public.ziruli_group_call_participants gp
    where gp.call_id=ziruli_group_call_links.call_id
      and gp.user_id=(select auth.uid()) and gp.state='joined'
  )
)
with check (
  (caller_id=(select auth.uid()) or callee_id=(select auth.uid()))
  and exists (
    select 1 from public.ziruli_group_call_participants gp
    where gp.call_id=ziruli_group_call_links.call_id
      and gp.user_id=(select auth.uid()) and gp.state='joined'
  )
);

create or replace function private.guard_ziruli_group_call_link_updates()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
begin
  if new.id is distinct from old.id
     or new.call_id is distinct from old.call_id
     or new.caller_id is distinct from old.caller_id
     or new.callee_id is distinct from old.callee_id
     or new.offer is distinct from old.offer
     or new.negotiation_round is distinct from old.negotiation_round
     or new.created_at is distinct from old.created_at then
    raise exception 'Group call link identity and offer are immutable' using errcode='42501';
  end if;
  if v_me not in (old.caller_id,old.callee_id) then
    raise exception 'Only a group call link participant may update it' using errcode='42501';
  end if;
  if new.status='closed'
     and new.answer is not distinct from old.answer
     and old.status<>'closed' then
    new.updated_at := now();
    return new;
  end if;
  if v_me=old.callee_id
     and old.answer is null
     and new.answer is not null
     and new.status='accepted'
     and old.status='pending' then
    new.updated_at := now();
    return new;
  end if;
  raise exception 'Group call links can only be accepted once or closed by a participant' using errcode='42501';
end;
$$;
