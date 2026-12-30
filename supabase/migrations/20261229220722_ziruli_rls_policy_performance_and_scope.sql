drop policy if exists "authenticated create conversations" on public.conversations;
create policy "authenticated create conversations" on public.conversations for insert to authenticated
with check (created_by = (select auth.uid()));

drop policy if exists "users manage own reactions" on public.message_reactions;
create policy "users insert own reactions" on public.message_reactions for insert to authenticated
with check (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
));
create policy "users update own reactions" on public.message_reactions for update to authenticated
using (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
))
with check (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
));
create policy "users delete own reactions" on public.message_reactions for delete to authenticated
using (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
));

drop policy if exists "users update own receipts" on public.message_receipts;
create policy "users update own receipts" on public.message_receipts for update to authenticated
using (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
))
with check (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
));
drop policy if exists "users write own receipts" on public.message_receipts;
create policy "users write own receipts" on public.message_receipts for insert to authenticated
with check (user_id = (select auth.uid()) and exists (
  select 1 from public.messages m where m.id = message_id and private.is_conversation_member(m.conversation_id)
));

drop policy if exists "users update own profile" on public.profiles;
create policy "users update own profile" on public.profiles for update to authenticated
using (id = (select auth.uid())) with check (id = (select auth.uid()));

drop policy if exists "admins manage invites" on public.conversation_invites;
create policy "admins insert invites" on public.conversation_invites for insert to authenticated
with check (created_by = (select auth.uid()) and private.is_conversation_admin(conversation_id));
create policy "admins update invites" on public.conversation_invites for update to authenticated
using (private.is_conversation_admin(conversation_id))
with check (created_by = (select auth.uid()) and private.is_conversation_admin(conversation_id));
create policy "admins delete invites" on public.conversation_invites for delete to authenticated
using (private.is_conversation_admin(conversation_id));

drop policy if exists "admins manage restrictions" on public.member_restrictions;
create policy "admins insert restrictions" on public.member_restrictions for insert to authenticated
with check (restricted_by = (select auth.uid()) and private.is_conversation_admin(conversation_id));
create policy "admins update restrictions" on public.member_restrictions for update to authenticated
using (private.is_conversation_admin(conversation_id))
with check (restricted_by = (select auth.uid()) and private.is_conversation_admin(conversation_id));
create policy "admins delete restrictions" on public.member_restrictions for delete to authenticated
using (private.is_conversation_admin(conversation_id));
