-- Independent group-call start/join permissions, enforced by database triggers.
alter table public.conversations
  add column if not exists group_allow_join_group_calls boolean not null default true;

alter table public.member_restrictions
  add column if not exists can_start_group_calls boolean not null default true,
  add column if not exists can_join_group_calls boolean not null default true;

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
  v_allowed boolean;
begin
  if p_action not in ('start','join') then return false; end if;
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

create or replace function private.enforce_ziruli_group_call_start_permission()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_kind text;
  v_enabled boolean;
begin
  select c.kind,c.group_allow_group_calls into v_kind,v_enabled
  from public.conversations c where c.id=new.conversation_id;
  if v_kind is distinct from 'group' or not coalesce(v_enabled,false) then
    raise exception 'ZIRULI_GROUP_CALLS_DISABLED';
  end if;
  if not private.is_conversation_member(new.conversation_id,new.started_by) then
    raise exception 'ZIRULI_GROUP_CALL_NOT_MEMBER';
  end if;
  if not private.ziruli_group_call_member_allowed(new.conversation_id,new.started_by,'start') then
    raise exception 'ZIRULI_GROUP_CALL_START_RESTRICTED';
  end if;
  return new;
end;
$$;

drop trigger if exists ziruli_group_call_start_permission on public.ziruli_group_calls;
create trigger ziruli_group_call_start_permission
before insert on public.ziruli_group_calls
for each row execute function private.enforce_ziruli_group_call_start_permission();

create or replace function private.enforce_ziruli_group_call_join_permission()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_conversation_id uuid;
  v_started_by uuid;
  v_allow_group_calls boolean;
  v_allow_join boolean;
  v_action text;
begin
  if new.state <> 'joined' then return new; end if;
  if tg_op='UPDATE' and old.state='joined' then return new; end if;
  select gc.conversation_id,gc.started_by,c.group_allow_group_calls,c.group_allow_join_group_calls
    into v_conversation_id,v_started_by,v_allow_group_calls,v_allow_join
  from public.ziruli_group_calls gc
  join public.conversations c on c.id=gc.conversation_id
  where gc.id=new.call_id and gc.status='active';
  if v_conversation_id is null or not coalesce(v_allow_group_calls,false) then
    raise exception 'ZIRULI_GROUP_CALL_JOIN_DISABLED';
  end if;
  if not private.is_conversation_member(v_conversation_id,new.user_id) then
    raise exception 'ZIRULI_GROUP_CALL_NOT_MEMBER';
  end if;
  v_action := case when new.user_id=v_started_by then 'start' else 'join' end;
  if new.user_id<>v_started_by and not coalesce(v_allow_join,true) then
    raise exception 'ZIRULI_GROUP_CALL_JOIN_DISABLED';
  end if;
  if not private.ziruli_group_call_member_allowed(v_conversation_id,new.user_id,v_action) then
    if v_action='start' then
      raise exception 'ZIRULI_GROUP_CALL_START_RESTRICTED';
    else
      raise exception 'ZIRULI_GROUP_CALL_JOIN_RESTRICTED';
    end if;
  end if;
  return new;
end;
$$;

drop trigger if exists ziruli_group_call_join_permission on public.ziruli_group_call_participants;
create trigger ziruli_group_call_join_permission
before insert or update of state on public.ziruli_group_call_participants
for each row execute function private.enforce_ziruli_group_call_join_permission();
