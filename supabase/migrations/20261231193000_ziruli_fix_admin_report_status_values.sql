
create or replace function public.ziruli_admin_review_report(p_report_id uuid, p_status text, p_admin_note text default null)
returns boolean language plpgsql security definer set search_path = public, auth
as $$
begin
  if coalesce(auth.jwt() -> 'app_metadata' ->> 'role', '') <> 'admin' then
    raise exception 'admin access required' using errcode = '42501';
  end if;
  if p_status not in ('open', 'reviewing', 'closed') then
    raise exception 'invalid report status' using errcode = '22023';
  end if;
  update public.user_reports set status = p_status,
    reviewed_at = case when p_status = 'open' then null else now() end,
    reviewed_by = case when p_status = 'open' then null else auth.uid() end,
    admin_note = nullif(left(trim(coalesce(p_admin_note, '')), 1000), '')
  where id = p_report_id;
  return found;
end;
$$;
