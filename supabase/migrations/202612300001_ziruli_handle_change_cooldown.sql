alter table public.profiles
  add column if not exists handle_changed_at timestamptz;

create policy "authenticated read profiles"
on public.profiles
for select
to authenticated
using (true);

create or replace function public.change_my_handle(p_new_handle text)
returns timestamptz
language plpgsql
security definer
set search_path = ''
as $$
declare
  changed_at timestamptz;
  normalized_handle text := btrim(p_new_handle);
begin
  if auth.uid() is null then
    raise exception 'Authentication required';
  end if;
  if normalized_handle !~ '^[A-Za-z0-9_]{3,24}$' then
    raise exception 'Handle must be 3-24 characters: English letters, numbers, underscore.';
  end if;
  update public.profiles
     set handle = normalized_handle,
         handle_changed_at = now(),
         updated_at = now()
   where id = auth.uid()
     and (handle_changed_at is null or handle_changed_at <= now() - interval '7 days')
  returning handle_changed_at into changed_at;
  if changed_at is null then
    if not exists (select 1 from public.profiles where id = auth.uid()) then
      raise exception 'Profile not found.';
    end if;
    raise exception 'You can change your handle once every 7 days.';
  end if;
  return changed_at;
end;
$$;
revoke all on function public.change_my_handle(text) from public;
revoke all on function public.change_my_handle(text) from anon;
grant execute on function public.change_my_handle(text) to authenticated;
