-- Explicitly expose the new public field to authenticated clients.
grant select (display_name), update (display_name) on table public.profiles to authenticated;
grant execute on function public.get_ziruli_profiles(uuid[]) to authenticated, service_role;
