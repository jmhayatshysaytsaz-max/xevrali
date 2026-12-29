create or replace function public.create_direct_conversation(p_other_user uuid)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := auth.uid();
  v_key text;
  v_conversation_id uuid;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  if p_other_user is null or p_other_user = v_me then raise exception 'Invalid recipient'; end if;
  if not exists (select 1 from auth.users where id = p_other_user) then raise exception 'Recipient not found'; end if;
  v_key := least(v_me::text, p_other_user::text) || ':' || greatest(v_me::text, p_other_user::text);
  insert into public.conversations(kind, direct_key, created_by)
  values ('direct', v_key, v_me)
  on conflict (direct_key) do update set direct_key = excluded.direct_key
  returning id into v_conversation_id;
  insert into public.conversation_members(conversation_id, user_id, role)
  values (v_conversation_id, v_me, 'member'), (v_conversation_id, p_other_user, 'member')
  on conflict (conversation_id, user_id) do nothing;
  return v_conversation_id;
end;
$$;
revoke all on function public.create_direct_conversation(uuid) from public;
revoke all on function public.create_direct_conversation(uuid) from anon;
grant execute on function public.create_direct_conversation(uuid) to authenticated;

create or replace function public.create_group_conversation(p_title text, p_kind text default 'group', p_description text default null)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me uuid := auth.uid();
  v_id uuid;
begin
  if v_me is null then raise exception 'Authentication required'; end if;
  if p_kind not in ('group','channel') then raise exception 'Invalid conversation kind'; end if;
  if length(trim(coalesce(p_title,''))) < 1 or length(p_title) > 100 then raise exception 'Invalid title'; end if;
  insert into public.conversations(kind,title,description,created_by)
  values (p_kind,trim(p_title),nullif(trim(coalesce(p_description,'')),''),v_me)
  returning id into v_id;
  insert into public.conversation_members(conversation_id,user_id,role)
  values (v_id,v_me,'owner');
  return v_id;
end;
$$;
revoke all on function public.create_group_conversation(text,text,text) from public;
revoke all on function public.create_group_conversation(text,text,text) from anon;
grant execute on function public.create_group_conversation(text,text,text) to authenticated;
