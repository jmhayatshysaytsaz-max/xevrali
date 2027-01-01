-- Distinguish the call starter from other participants when join permission is disabled.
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
