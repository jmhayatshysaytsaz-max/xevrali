create or replace function public.gconnect_call_participant_allowed(target_call uuid)
returns boolean
language sql
stable
security definer
set search_path = public, auth, pg_temp
as $function$
  select exists (
    select 1
    from public.gconnect_calls c
    where c.id = target_call
      and (c.caller_id = (select auth.uid()) or c.callee_id = (select auth.uid()))
      and exists (
        select 1 from public.gconnect_conversation_members m
        where m.conversation_id=c.conversation_id and m.user_id=c.caller_id and m.banned_at is null
      )
      and exists (
        select 1 from public.gconnect_conversation_members m
        where m.conversation_id=c.conversation_id and m.user_id=c.callee_id and m.banned_at is null
      )
      and not exists (
        select 1 from public.gconnect_blocked_users b
        where (b.owner_id=c.caller_id and b.blocked_id=c.callee_id)
           or (b.owner_id=c.callee_id and b.blocked_id=c.caller_id)
      )
  );
$function$;

revoke all on function public.gconnect_call_participant_allowed(uuid) from public, anon;
grant execute on function public.gconnect_call_participant_allowed(uuid) to authenticated;

drop policy if exists "gconnect calls participant insert" on public.gconnect_calls;
create policy "gconnect calls participant insert"
on public.gconnect_calls for insert to authenticated
with check (
  started_by = (select auth.uid())
  and caller_id = (select auth.uid())
  and callee_id is not null
  and callee_id <> (select auth.uid())
  and public.gconnect_is_member(conversation_id)
  and exists (
    select 1 from public.gconnect_conversation_members target_member
    where target_member.conversation_id = gconnect_calls.conversation_id
      and target_member.user_id = gconnect_calls.callee_id
      and target_member.banned_at is null
  )
  and not exists (
    select 1 from public.gconnect_blocked_users b
    where (b.owner_id = caller_id and b.blocked_id = callee_id)
       or (b.owner_id = callee_id and b.blocked_id = caller_id)
  )
);

drop policy if exists "gconnect calls participant read" on public.gconnect_calls;
create policy "gconnect calls participant read"
on public.gconnect_calls for select to authenticated
using (public.gconnect_call_participant_allowed(id));

drop policy if exists "gconnect calls participant update" on public.gconnect_calls;
create policy "gconnect calls participant update"
on public.gconnect_calls for update to authenticated
using (public.gconnect_call_participant_allowed(id))
with check (public.gconnect_call_participant_allowed(id));

drop policy if exists "gconnect ice participants" on public.gconnect_call_ice_candidates;
create policy "gconnect ice participants"
on public.gconnect_call_ice_candidates for select to authenticated
using (public.gconnect_call_participant_allowed(call_id));

drop policy if exists "gconnect ice sender insert" on public.gconnect_call_ice_candidates;
create policy "gconnect ice sender insert"
on public.gconnect_call_ice_candidates for insert to authenticated
with check (
  sender_id = (select auth.uid())
  and public.gconnect_call_participant_allowed(call_id)
);

drop policy if exists "gconnect report own insert" on public.gconnect_user_reports;
create policy "gconnect report own insert"
on public.gconnect_user_reports for insert to authenticated
with check (
  reporter_id = (select auth.uid())
  and (reported_user_id is null or reported_user_id <> (select auth.uid()))
  and (
    conversation_id is null
    or (
      public.gconnect_is_member(conversation_id)
      and (
        reported_user_id is null
        or exists (
          select 1 from public.gconnect_conversation_members m
          where m.conversation_id = gconnect_user_reports.conversation_id
            and m.user_id = gconnect_user_reports.reported_user_id
        )
      )
    )
  )
  and (
    message_id is null
    or exists (
      select 1 from public.gconnect_messages m
      where m.id = gconnect_user_reports.message_id
        and m.conversation_id = gconnect_user_reports.conversation_id
        and (gconnect_user_reports.reported_user_id is null or m.sender_id = gconnect_user_reports.reported_user_id)
    )
  )
);
