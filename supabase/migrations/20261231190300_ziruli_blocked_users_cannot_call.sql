drop policy if exists ziruli_calls_caller_insert on public.ziruli_calls;
create policy ziruli_calls_caller_insert on public.ziruli_calls for insert to authenticated
with check (
 caller_id = auth.uid()
 and exists (
   select 1 from public.conversation_members a
   where a.conversation_id=ziruli_calls.conversation_id and a.user_id=auth.uid()
 )
 and exists (
   select 1 from public.conversation_members b
   where b.conversation_id=ziruli_calls.conversation_id and b.user_id=ziruli_calls.callee_id
 )
 and (select kind from public.conversations c where c.id=ziruli_calls.conversation_id) = 'direct'
 and not exists (
   select 1 from public.user_blocks b
   where (b.blocker_id=auth.uid() and b.blocked_id=ziruli_calls.callee_id)
      or (b.blocker_id=ziruli_calls.callee_id and b.blocked_id=auth.uid())
 )
);
drop policy if exists ziruli_call_ice_participant_insert on public.ziruli_call_ice_candidates;
create policy ziruli_call_ice_participant_insert on public.ziruli_call_ice_candidates for insert to authenticated
with check (
 sender_id=auth.uid()
 and exists (
   select 1 from public.ziruli_calls c
   where c.id=call_id and auth.uid() in (c.caller_id,c.callee_id)
     and not exists (
       select 1 from public.user_blocks b
       where (b.blocker_id=c.caller_id and b.blocked_id=c.callee_id)
          or (b.blocker_id=c.callee_id and b.blocked_id=c.caller_id)
     )
 )
);
