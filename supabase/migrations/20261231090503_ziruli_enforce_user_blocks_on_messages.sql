create or replace function private.is_user_blocked_in_conversation(p_conversation_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $function$
  select exists (
    select 1
    from public.conversation_members other_member
    join public.user_blocks b
      on (b.blocker_id = (select auth.uid()) and b.blocked_id = other_member.user_id)
      or (b.blocker_id = other_member.user_id and b.blocked_id = (select auth.uid()))
    where other_member.conversation_id = p_conversation_id
      and other_member.user_id <> (select auth.uid())
  );
$function$;

revoke all on function private.is_user_blocked_in_conversation(uuid) from public, anon;
grant execute on function private.is_user_blocked_in_conversation(uuid) to authenticated;

drop policy if exists "members send own messages" on public.messages;
create policy "members send own messages"
  on public.messages for insert to authenticated
  with check (
    sender_id = (select auth.uid())
    and private.is_conversation_member(conversation_id)
    and not private.is_user_blocked_in_conversation(conversation_id)
  );
