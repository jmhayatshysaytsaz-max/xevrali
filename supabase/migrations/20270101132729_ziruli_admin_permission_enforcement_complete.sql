-- Apply owner-configured start/join scopes to administrator group call permissions.
create or replace function private.ziruli_group_call_member_allowed(
  p_conversation_id uuid,
  p_user_id uuid,
  p_action text
)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_role text;
  v_allowed boolean;
begin
  if p_action not in ('start','join') then return false; end if;
  select role into v_role
  from public.conversation_members
  where conversation_id=p_conversation_id and user_id=p_user_id and banned_at is null;
  if v_role is null then return false; end if;
  if v_role='admin' and not private.has_ziruli_group_permission(
    p_conversation_id,p_user_id,
    case when p_action='start' then 'start_group_calls' else 'join_group_calls' end
  ) then
    return false;
  end if;
  if v_role='owner' then return true; end if;
  if p_action='start' then
    select mr.can_start_group_calls into v_allowed
    from public.member_restrictions mr
    where mr.conversation_id=p_conversation_id
      and mr.user_id=p_user_id
      and (mr.expires_at is null or mr.expires_at>now())
    order by mr.created_at desc limit 1;
  else
    select mr.can_join_group_calls into v_allowed
    from public.member_restrictions mr
    where mr.conversation_id=p_conversation_id
      and mr.user_id=p_user_id
      and (mr.expires_at is null or mr.expires_at>now())
    order by mr.created_at desc limit 1;
  end if;
  return coalesce(v_allowed,true);
end;
$$;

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
  v_me uuid := auth.uid();
  v_my_role text;
  v_target_role text;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  if v_me=p_target_user_id then raise exception 'You cannot moderate yourself'; end if;
  if not private.is_conversation_admin(p_conversation_id,v_me) then
    raise exception 'Only group administrators can manage members';
  end if;
  select role into v_my_role from public.conversation_members
  where conversation_id=p_conversation_id and user_id=v_me;
  select role into v_target_role from public.conversation_members
  where conversation_id=p_conversation_id and user_id=p_target_user_id;
  if not found then raise exception 'Target member not found'; end if;
  if v_target_role='owner' then raise exception 'The group owner cannot be changed or removed'; end if;
  if v_target_role='admin' and v_my_role<>'owner' then
    raise exception 'Only the group owner can manage another administrator';
  end if;
  if p_action='promote_admin'
     and not private.has_ziruli_group_permission(p_conversation_id,v_me,'appoint_admin') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_APPOINT_ADMIN';
  end if;
  if p_action='demote_admin' and v_my_role<>'owner' then
    raise exception 'Only the group owner can change administrator roles';
  end if;
  if p_action in ('remove_member','ban_member','unban_member')
     and not private.has_ziruli_group_permission(p_conversation_id,v_me,'remove_members') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_REMOVE_MEMBERS';
  end if;
  case p_action
    when 'promote_admin' then
      if v_target_role<>'member' then raise exception 'Target is not a regular member'; end if;
      update public.conversation_members set role='admin',permissions='{}'::jsonb
      where conversation_id=p_conversation_id and user_id=p_target_user_id;
    when 'demote_admin' then
      if v_target_role<>'admin' then raise exception 'Target is not an administrator'; end if;
      update public.conversation_members set role='member',permissions='{}'::jsonb
      where conversation_id=p_conversation_id and user_id=p_target_user_id;
    when 'remove_member' then
      delete from public.conversation_members where conversation_id=p_conversation_id and user_id=p_target_user_id;
    when 'ban_member' then
      update public.conversation_members set banned_at=now() where conversation_id=p_conversation_id and user_id=p_target_user_id;
    when 'unban_member' then
      update public.conversation_members set banned_at=null where conversation_id=p_conversation_id and user_id=p_target_user_id;
    else
      raise exception 'Unsupported member action';
  end case;
end;
$$;
