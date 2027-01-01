-- Role-checked group member moderation.
create or replace function public.manage_ziruli_group_member(
  p_conversation_id uuid,
  p_target_user_id uuid,
  p_action text
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_my_role text;
  v_target_role text;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  if v_me = p_target_user_id then raise exception 'You cannot moderate yourself'; end if;
  if not private.is_conversation_admin(p_conversation_id, v_me) then
    raise exception 'Only group administrators can manage members';
  end if;

  select role into v_my_role
  from public.conversation_members
  where conversation_id = p_conversation_id and user_id = v_me;

  select role into v_target_role
  from public.conversation_members
  where conversation_id = p_conversation_id and user_id = p_target_user_id;

  if not found then raise exception 'Target member not found'; end if;
  if v_target_role = 'owner' then raise exception 'The group owner cannot be changed or removed'; end if;
  if v_target_role = 'admin' and v_my_role <> 'owner' then
    raise exception 'Only the group owner can manage another administrator';
  end if;

  if p_action in ('promote_admin','demote_admin') and v_my_role <> 'owner' then
    raise exception 'Only the group owner can change administrator roles';
  end if;

  case p_action
    when 'promote_admin' then
      if v_target_role <> 'member' then raise exception 'Target is not a regular member'; end if;
      update public.conversation_members set role = 'admin'
      where conversation_id = p_conversation_id and user_id = p_target_user_id;
    when 'demote_admin' then
      if v_target_role <> 'admin' then raise exception 'Target is not an administrator'; end if;
      update public.conversation_members set role = 'member'
      where conversation_id = p_conversation_id and user_id = p_target_user_id;
    when 'remove_member' then
      delete from public.conversation_members
      where conversation_id = p_conversation_id and user_id = p_target_user_id;
    when 'ban_member' then
      update public.conversation_members set banned_at = now()
      where conversation_id = p_conversation_id and user_id = p_target_user_id;
    when 'unban_member' then
      update public.conversation_members set banned_at = null
      where conversation_id = p_conversation_id and user_id = p_target_user_id;
    else
      raise exception 'Unsupported member action';
  end case;
end;
$$;

revoke all on function public.manage_ziruli_group_member(uuid,uuid,text) from public, anon;
grant execute on function public.manage_ziruli_group_member(uuid,uuid,text) to authenticated;
