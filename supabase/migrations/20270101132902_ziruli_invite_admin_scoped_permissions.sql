-- Close direct-table invite paths so an admin cannot bypass add_members scope.
drop policy if exists "admins insert invites" on public.conversation_invites;
create policy "admins insert invites" on public.conversation_invites
for insert to authenticated
with check (
  created_by=(select auth.uid())
  and private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'add_members')
);
drop policy if exists "admins update invites" on public.conversation_invites;
create policy "admins update invites" on public.conversation_invites
for update to authenticated
using (private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'add_members'))
with check (
  created_by=(select auth.uid())
  and private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'add_members')
);
drop policy if exists "admins delete invites" on public.conversation_invites;
create policy "admins delete invites" on public.conversation_invites
for delete to authenticated
using (private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'add_members'));
