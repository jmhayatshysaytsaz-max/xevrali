alter table public.profiles
  add column if not exists public_code_confirmed boolean not null default false;

create or replace function public.set_my_public_code(p_code text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if p_code is null or btrim(p_code) !~ '^[0-9]{8}$' then
    raise exception 'Public code must contain exactly 8 digits.';
  end if;
  if exists (
    select 1 from public.profiles p
    where p.public_code = btrim(p_code) and p.id <> auth.uid()
  ) then
    raise exception 'This public code is already in use.';
  end if;
  update public.profiles
  set public_code = btrim(p_code), public_code_confirmed = true, updated_at = now()
  where id = auth.uid();
  if not found then raise exception 'Profile not found.'; end if;
end;
$$;

create or replace function public.find_user_by_public_code(p_code text)
returns uuid
language sql
security definer
set search_path = ''
as $$
  select p.id
  from public.profiles p
  where p.public_code = btrim(p_code)
    and p.public_code_confirmed = true
    and p.id <> auth.uid()
  limit 1;
$$;

revoke all on function public.set_my_public_code(text) from public;
revoke all on function public.set_my_public_code(text) from anon;
grant execute on function public.set_my_public_code(text) to authenticated;
revoke all on function public.find_user_by_public_code(text) from public;
revoke all on function public.find_user_by_public_code(text) from anon;
grant execute on function public.find_user_by_public_code(text) to authenticated;
