
drop policy if exists "ziruli admins can read reports" on public.user_reports;
create policy "ziruli admins can read reports" on public.user_reports
for select to authenticated
using ((select auth.jwt() -> 'app_metadata' ->> 'role') = 'admin');

drop policy if exists "ziruli admins can update reports" on public.user_reports;
create policy "ziruli admins can update reports" on public.user_reports
for update to authenticated
using ((select auth.jwt() -> 'app_metadata' ->> 'role') = 'admin')
with check ((select auth.jwt() -> 'app_metadata' ->> 'role') = 'admin');

create or replace function public.ziruli_admin_list_reports(p_status text default 'open', p_limit integer default 50)
returns table (id uuid, reporter_id uuid, reported_user_id uuid, conversation_id uuid, message_id uuid,
  reason text, status text, created_at timestamptz, reviewed_at timestamptz, reviewed_by uuid, admin_note text)
language plpgsql security invoker set search_path = public, auth
as $$
begin
  if coalesce(auth.jwt() -> 'app_metadata' ->> 'role', '') <> 'admin' then
    raise exception 'admin access required' using errcode = '42501';
  end if;
  return query
  select r.id, r.reporter_id, r.reported_user_id, r.conversation_id, r.message_id,
    r.reason, r.status, r.created_at, r.reviewed_at, r.reviewed_by, r.admin_note
  from public.user_reports r
  where p_status is null or p_status = 'all' or r.status = p_status
  order by r.created_at desc limit least(greatest(coalesce(p_limit, 50), 1), 200);
end;
$$;

create or replace function public.ziruli_admin_review_report(p_report_id uuid, p_status text, p_admin_note text default null)
returns boolean language plpgsql security invoker set search_path = public, auth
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
