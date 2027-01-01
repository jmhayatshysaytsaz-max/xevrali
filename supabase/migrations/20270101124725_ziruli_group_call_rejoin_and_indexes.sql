alter table public.ziruli_group_call_links
  add column if not exists negotiation_round integer not null default 1;

alter table public.ziruli_group_call_links
  drop constraint if exists ziruli_group_call_links_call_id_caller_id_callee_id_key;

create unique index if not exists ziruli_group_call_links_round_uidx
  on public.ziruli_group_call_links(call_id,caller_id,callee_id,negotiation_round);

create index if not exists ziruli_group_calls_started_by_idx
  on public.ziruli_group_calls(started_by);
create index if not exists ziruli_group_call_participants_user_idx
  on public.ziruli_group_call_participants(user_id,call_id);
create index if not exists ziruli_group_call_links_caller_idx
  on public.ziruli_group_call_links(caller_id,call_id);
create index if not exists ziruli_group_call_links_callee_idx
  on public.ziruli_group_call_links(callee_id,call_id);
create index if not exists ziruli_group_call_ice_sender_idx
  on public.ziruli_group_call_ice_candidates(sender_id,link_id);

create or replace function public.ziruli_leave_group_call(p_call_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := (select auth.uid());
  v_conversation_id uuid;
  v_started_by uuid;
  v_next_host uuid;
  v_remaining integer;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  select conversation_id,started_by into v_conversation_id,v_started_by
  from public.ziruli_group_calls where id=p_call_id;
  if v_conversation_id is null then return; end if;
  perform 1 from public.conversations where id=v_conversation_id for update;
  perform 1 from public.ziruli_group_calls where id=p_call_id for update;

  update public.ziruli_group_call_participants
  set state='left',left_at=now(),last_seen_at=now()
  where call_id=p_call_id and user_id=v_me and state='joined';

  update public.ziruli_group_call_links
  set status='closed',updated_at=now()
  where call_id=p_call_id and status<>'closed'
    and (caller_id=v_me or callee_id=v_me);

  if v_started_by=v_me then
    select gp.user_id into v_next_host
    from public.ziruli_group_call_participants gp
    join public.conversation_members cm
      on cm.conversation_id=v_conversation_id and cm.user_id=gp.user_id
    where gp.call_id=p_call_id and gp.state='joined'
      and gp.last_seen_at >= now()-interval '30 seconds'
      and cm.banned_at is null
    order by case when cm.role in ('owner','admin') then 0 else 1 end,gp.joined_at
    limit 1;
    if v_next_host is not null then
      update public.ziruli_group_calls set started_by=v_next_host where id=p_call_id;
    end if;
  end if;

  select count(*) into v_remaining from public.ziruli_group_call_participants
  where call_id=p_call_id and state='joined'
    and last_seen_at >= now()-interval '30 seconds';
  if v_remaining=0 then
    update public.ziruli_group_calls set status='ended',ended_at=now()
    where id=p_call_id and status='active';
    update public.ziruli_group_call_links set status='closed',updated_at=now()
    where call_id=p_call_id;
  end if;
end;
$$;

revoke all on function public.ziruli_leave_group_call(uuid) from public,anon;
grant execute on function public.ziruli_leave_group_call(uuid) to authenticated;
