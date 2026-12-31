
create or replace function public.ziruli_is_admin()
returns boolean language sql stable security invoker set search_path = public, auth
as $$ select coalesce(auth.jwt() -> 'app_metadata' ->> 'role', '') = 'admin' $$;
revoke all on function public.ziruli_is_admin() from public, anon;
grant execute on function public.ziruli_is_admin() to authenticated;
