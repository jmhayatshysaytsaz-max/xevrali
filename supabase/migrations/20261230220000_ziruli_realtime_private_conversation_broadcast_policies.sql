-- Private, ephemeral Realtime broadcast access for conversation members.
-- Channel topic format: conversation:<conversation-uuid>
-- Broadcast payloads are not persisted by the application.

create policy "ziruli_conversation_members_receive_broadcast"
on realtime.messages
for select
to authenticated
using (
  extension = 'broadcast'
  and exists (
    select 1
    from public.conversation_members cm
    where cm.conversation_id::text = split_part(realtime.topic(), ':', 2)
      and cm.user_id = (select auth.uid())
      and cm.banned_at is null
  )
);

create policy "ziruli_conversation_members_send_broadcast"
on realtime.messages
for insert
to authenticated
with check (
  extension = 'broadcast'
  and exists (
    select 1
    from public.conversation_members cm
    where cm.conversation_id::text = split_part(realtime.topic(), ':', 2)
      and cm.user_id = (select auth.uid())
      and cm.banned_at is null
  )
);
