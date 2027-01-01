-- Per-admin granular permissions. Owner always retains full control.
create or replace function private.has_ziruli_group_permission(
  p_conversation_id uuid,
  p_user_id uuid,
  p_permission text
)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_role text;
  v_permissions jsonb;
  v_value text;
begin
  if p_permission not in (
    'change_group_name','change_group_photo','change_group_description',
    'add_members','remove_members','appoint_admin','restrict_members',
    'manage_group_permissions','start_group_calls','join_group_calls',
    'manage_call_participants'
  ) then return false; end if;
  select cm.role,coalesce(cm.permissions,'{}'::jsonb)
    into v_role,v_permissions
  from public.conversation_members cm
  where cm.conversation_id=p_conversation_id
    and cm.user_id=p_user_id
    and cm.banned_at is null;
  if v_role='owner' then return true; end if;
  if v_role<>'admin' then return false; end if;
  if not (v_permissions ? p_permission) then return true; end if;
  v_value := v_permissions->>p_permission;
  return coalesce(v_value='true',false);
exception when others then
  return false;
end;
$$;

create or replace function public.set_ziruli_admin_permissions(
  p_conversation_id uuid,
  p_target_user_id uuid,
  p_permissions jsonb
)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_role text;
  v_key text;
  v_allowed constant text[] := array[
    'change_group_name','change_group_photo','change_group_description',
    'add_members','remove_members','appoint_admin','restrict_members',
    'manage_group_permissions','start_group_calls','join_group_calls',
    'manage_call_participants'
  ];
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not private.is_conversation_admin(p_conversation_id,auth.uid()) then
    raise exception 'Only the group owner can edit administrator permissions';
  end if;
  select role into v_role from public.conversation_members
  where conversation_id=p_conversation_id and user_id=auth.uid();
  if v_role<>'owner' then raise exception 'Only the group owner can edit administrator permissions'; end if;
  select role into v_role from public.conversation_members
  where conversation_id=p_conversation_id and user_id=p_target_user_id and banned_at is null;
  if v_role<>'admin' then raise exception 'Target must be an active administrator'; end if;
  if p_permissions is null or jsonb_typeof(p_permissions)<>'object' then
    raise exception 'Permissions must be a JSON object';
  end if;
  for v_key in select jsonb_object_keys(p_permissions) loop
    if not (v_key = any(v_allowed)) then
      raise exception 'Unsupported administrator permission: %',v_key;
    end if;
    if jsonb_typeof(p_permissions->v_key)<>'boolean' then
      raise exception 'Administrator permission values must be boolean';
    end if;
  end loop;
  update public.conversation_members set permissions=p_permissions
  where conversation_id=p_conversation_id and user_id=p_target_user_id;
end;
$$;

grant execute on function public.set_ziruli_admin_permissions(uuid,uuid,jsonb) to authenticated;

create or replace function private.guard_ziruli_group_admin_conversation_updates()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_role text;
  v_me uuid := auth.uid();
begin
  if v_me is null then return new; end if;
  if old.kind<>'group' then return new; end if;
  select role into v_role from public.conversation_members
  where conversation_id=old.id and user_id=v_me and banned_at is null;
  if v_role='owner' then return new; end if;
  if v_role<>'admin' then return new; end if;
  if new.title is distinct from old.title
     and not private.has_ziruli_group_permission(old.id,v_me,'change_group_name') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_CHANGE_GROUP_NAME';
  end if;
  if new.description is distinct from old.description
     and not private.has_ziruli_group_permission(old.id,v_me,'change_group_description') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_CHANGE_GROUP_DESCRIPTION';
  end if;
  if new.avatar_path is distinct from old.avatar_path
     and not private.has_ziruli_group_permission(old.id,v_me,'change_group_photo') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_CHANGE_GROUP_PHOTO';
  end if;
  if (
    new.group_allow_messages is distinct from old.group_allow_messages
    or new.group_allow_media is distinct from old.group_allow_media
    or new.group_allow_files is distinct from old.group_allow_files
    or new.group_allow_group_calls is distinct from old.group_allow_group_calls
    or new.group_allow_images is distinct from old.group_allow_images
    or new.group_allow_videos is distinct from old.group_allow_videos
    or new.group_allow_voice_messages is distinct from old.group_allow_voice_messages
    or new.group_allow_group_video_calls is distinct from old.group_allow_group_video_calls
    or new.group_allow_join_group_calls is distinct from old.group_allow_join_group_calls
  ) and not private.has_ziruli_group_permission(old.id,v_me,'manage_group_permissions') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_MANAGE_GROUP_PERMISSIONS';
  end if;
  return new;
end;
$$;

drop trigger if exists ziruli_guard_group_admin_conversation_updates on public.conversations;
create trigger ziruli_guard_group_admin_conversation_updates
before update on public.conversations
for each row execute function private.guard_ziruli_group_admin_conversation_updates();

drop policy if exists "admins insert restrictions" on public.member_restrictions;
create policy "admins insert restrictions" on public.member_restrictions
for insert to authenticated
with check (
  restricted_by=(select auth.uid())
  and private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'restrict_members')
);
drop policy if exists "admins update restrictions" on public.member_restrictions;
create policy "admins update restrictions" on public.member_restrictions
for update to authenticated
using (private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'restrict_members'))
with check (
  restricted_by=(select auth.uid())
  and private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'restrict_members')
);
drop policy if exists "admins delete restrictions" on public.member_restrictions;
create policy "admins delete restrictions" on public.member_restrictions
for delete to authenticated
using (private.has_ziruli_group_permission(conversation_id,(select auth.uid()),'restrict_members'));

create or replace function public.create_conversation_invite(p_conversation_id uuid)
returns text
language plpgsql
set search_path = ''
as $$
declare invite_code text := replace(gen_random_uuid()::text,'-','');
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not private.has_ziruli_group_permission(p_conversation_id,auth.uid(),'add_members') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_ADD_MEMBERS';
  end if;
  insert into public.conversation_invites(conversation_id,code,created_by)
  values (p_conversation_id,invite_code,auth.uid());
  return invite_code;
end;
$$;

create or replace function public.create_conversation_invite(
  p_conversation_id uuid,
  p_expires_in_hours integer
)
returns text
language plpgsql
set search_path = ''
as $$
declare
  invite_code text := replace(gen_random_uuid()::text,'-','');
  expiry timestamptz;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not private.has_ziruli_group_permission(p_conversation_id,auth.uid(),'add_members') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_ADD_MEMBERS';
  end if;
  if p_expires_in_hours is not null and p_expires_in_hours not between 1 and 720 then
    raise exception 'Invite expiry must be between 1 and 720 hours.';
  end if;
  if p_expires_in_hours is not null then expiry := now() + make_interval(hours=>p_expires_in_hours); end if;
  insert into public.conversation_invites(conversation_id,code,created_by,expires_at)
  values (p_conversation_id,invite_code,auth.uid(),expiry);
  return invite_code;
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
      delete from public.conversation_members
      where conversation_id=p_conversation_id and user_id=p_target_user_id;
    when 'ban_member' then
      update public.conversation_members set banned_at=now()
      where conversation_id=p_conversation_id and user_id=p_target_user_id;
    when 'unban_member' then
      update public.conversation_members set banned_at=null
      where conversation_id=p_conversation_id and user_id=p_target_user_id;
    else
      raise exception 'Unsupported member action';
  end case;
end;
$$;
