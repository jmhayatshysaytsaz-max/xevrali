-- Stable public 8-digit identifier for ZIRULI contacts.
create or replace function public.generate_ziruli_public_code()
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
  candidate text;
begin
  loop
    candidate := lpad((10000000 + floor(random() * 90000000)::bigint)::text, 8, '0');
    exit when not exists (
      select 1 from public.profiles p where p.public_code = candidate
    );
  end loop;
  return candidate;
end;
$$;

alter table public.profiles add column if not exists public_code text;

create unique index if not exists profiles_public_code_unique
  on public.profiles(public_code)
  where public_code is not null;

create or replace function private.assign_ziruli_public_code()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.public_code is null or new.public_code !~ '^[0-9]{8}$' then
    new.public_code := public.generate_ziruli_public_code();
  end if;
  return new;
end;
$$;

drop trigger if exists profiles_assign_ziruli_public_code on public.profiles;
create trigger profiles_assign_ziruli_public_code
before insert on public.profiles
for each row execute function private.assign_ziruli_public_code();

update public.profiles
set public_code = public.generate_ziruli_public_code()
where public_code is null or public_code !~ '^[0-9]{8}$';

create or replace function public.find_user_by_public_code(p_code text)
returns uuid
language sql
security invoker
set search_path = ''
as $$
  select p.id
  from public.profiles p
  where p.public_code = btrim(p_code)
    and p.id <> auth.uid()
  limit 1;
$$;

revoke all on function public.find_user_by_public_code(text) from public;
revoke all on function public.find_user_by_public_code(text) from anon;
grant execute on function public.find_user_by_public_code(text) to authenticated;
