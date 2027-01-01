create or replace function public.ziruli_guard_call_updates()
returns trigger language plpgsql set search_path = public, auth as $$
begin
  if new.id <> old.id or new.conversation_id <> old.conversation_id
     or new.caller_id <> old.caller_id or new.callee_id <> old.callee_id
     or new.call_type <> old.call_type or new.offer <> old.offer
     or new.created_at <> old.created_at then
    raise exception 'Call identity and offer are immutable' using errcode = '42501';
  end if;
  if auth.uid() = old.caller_id then
    if new.answer is distinct from old.answer
       or new.status not in ('ended') then
      raise exception 'Caller may only end an outgoing call' using errcode = '42501';
    end if;
  elsif auth.uid() = old.callee_id then
    if new.status not in ('accepted','rejected','ended') then
      raise exception 'Callee may only accept, reject or end a call' using errcode = '42501';
    end if;
    if new.answer is distinct from old.answer and new.status <> 'accepted' then
      raise exception 'Answer SDP is only allowed when accepting' using errcode = '42501';
    end if;
  else
    raise exception 'Not a call participant' using errcode = '42501';
  end if;
  return new;
end;
$$;
drop trigger if exists ziruli_guard_call_updates on public.ziruli_calls;
create trigger ziruli_guard_call_updates before update on public.ziruli_calls
for each row execute function public.ziruli_guard_call_updates();
