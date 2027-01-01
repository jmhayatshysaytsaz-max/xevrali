-- Enforce read-receipt privacy at the database boundary, not only in the Android UI.
drop policy if exists "gconnect receipts insert own" on public.gconnect_message_receipts;
create policy "gconnect receipts insert own"
on public.gconnect_message_receipts for insert to authenticated
with check (
  user_id = (select auth.uid())
  and exists (
    select 1 from public.gconnect_messages m
    where m.id = gconnect_message_receipts.message_id
      and public.gconnect_is_member(m.conversation_id)
  )
  and (
    read_at is null
    or coalesce((select s.read_receipts_enabled from public.gconnect_user_settings s
      where s.user_id = (select auth.uid())), true) = true
  )
);
drop policy if exists "gconnect receipts update own" on public.gconnect_message_receipts;
create policy "gconnect receipts update own"
on public.gconnect_message_receipts for update to authenticated
using (user_id = (select auth.uid()))
with check (
  user_id = (select auth.uid())
  and exists (
    select 1 from public.gconnect_messages m
    where m.id = gconnect_message_receipts.message_id
      and public.gconnect_is_member(m.conversation_id)
  )
  and (
    read_at is null
    or coalesce((select s.read_receipts_enabled from public.gconnect_user_settings s
      where s.user_id = (select auth.uid())), true) = true
  )
);
