create or replace function private.enforce_handle_change_cooldown()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if new.handle is distinct from old.handle then
    if old.handle_changed_at is not null
       and old.handle_changed_at > now() - interval '7 days' then
      raise exception 'You can change your handle once every 7 days.';
    end if;
    new.handle_changed_at := now();
  end if;
  return new;
end;
$$;

drop trigger if exists profiles_enforce_handle_change_cooldown on public.profiles;
create trigger profiles_enforce_handle_change_cooldown
before update of handle on public.profiles
for each row execute function private.enforce_handle_change_cooldown();

grant update (handle) on table public.profiles to authenticated;

create or replace function public.change_my_handle(p_new_handle text)
returns timestamptz
language plpgsql
security invoker
set search_path = ''
as $$
declare
  changed_at timestamptz;
  normalized_handle text := btrim(p_new_handle);
begin
  if auth.uid() is null then
    raise exception 'Authentication required';
  end if;
  if normalized_handle is null or normalized_handle !~ '^[A-Za-z0-9_]{3,24}$' then
    raise exception 'Handle must be 3-24 characters: English letters, numbers, underscore.';
  end if;
  update public.profiles
     set handle = normalized_handle
   where id = auth.uid()
  returning handle_changed_at into changed_at;
  if changed_at is null then
    raise exception 'Profile not found.';
  end if;
  return changed_at;
end;
$$;
revoke all on function public.change_my_handle(text) from public;
revoke all on function public.change_my_handle(text) from anon;
grant execute on function public.change_my_handle(text) to authenticated;
