-- GConnect moderation: explicit server-side admin allowlist and protected report workflow.
create table if not exists public.gconnect_admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  role text not null default 'moderator' check (role in ('moderator','super_admin')),
  active boolean not null default true,
  created_at timestamptz not null default now()
);
alter table public.gconnect_admins enable row level security;
revoke all on public.gconnect_admins from public, anon, authenticated;
alter table public.gconnect_user_reports
  add column if not exists admin_note text,
  add column if not exists reviewed_by uuid references auth.users(id),
  add column if not exists reviewed_at timestamptz;
create or replace function public.gconnect_is_admin()
returns boolean language sql stable security definer
set search_path = public, auth, pg_temp
as $$
  select exists (select 1 from public.gconnect_admins a
    where a.user_id = (select auth.uid()) and a.active = true);
$$;
revoke all on function public.gconnect_is_admin() from public, anon;
grant execute on function public.gconnect_is_admin() to authenticated;
create or replace function public.gconnect_admin_list_reports(p_status text default 'open', p_limit integer default 50)
returns table (
  id uuid, reporter_id uuid, reporter_name text, reported_user_id uuid, reported_user_name text,
  conversation_id uuid, message_id uuid, reason text, status text, created_at timestamptz,
  admin_note text, reviewed_by uuid, reviewed_at timestamptz
)
language plpgsql stable security definer
set search_path = public, auth, pg_temp
as $$
begin
  if not public.gconnect_is_admin() then raise exception 'admin access required' using errcode = '42501'; end if;
  if p_status not in ('open','reviewing','closed','rejected','all') then raise exception 'invalid report status' using errcode = '22023'; end if;
  return query
    select r.id, r.reporter_id, rp.display_name, r.reported_user_id, tp.display_name,
      r.conversation_id, r.message_id, r.reason, r.status, r.created_at,
      r.admin_note, r.reviewed_by, r.reviewed_at
    from public.gconnect_user_reports r
    left join public.gconnect_profiles rp on rp.id = r.reporter_id
    left join public.gconnect_profiles tp on tp.id = r.reported_user_id
    where p_status = 'all' or r.status = p_status
    order by r.created_at desc limit greatest(1, least(coalesce(p_limit,50),100));
end;
$$;
revoke all on function public.gconnect_admin_list_reports(text,integer) from public, anon;
grant execute on function public.gconnect_admin_list_reports(text,integer) to authenticated;
create or replace function public.gconnect_admin_review_report(p_report_id uuid, p_status text, p_note text default null)
returns boolean language plpgsql security definer
set search_path = public, auth, pg_temp
as $$
begin
  if not public.gconnect_is_admin() then raise exception 'admin access required' using errcode = '42501'; end if;
  if p_status not in ('reviewing','closed','rejected') then raise exception 'invalid report status' using errcode = '22023'; end if;
  update public.gconnect_user_reports set status=p_status,
    admin_note=nullif(left(trim(coalesce(p_note,'')),1000),''),
    reviewed_by=(select auth.uid()), reviewed_at=now()
  where id=p_report_id;
  if not found then raise exception 'report not found' using errcode = 'P0002'; end if;
  return true;
end;
$$;
revoke all on function public.gconnect_admin_review_report(uuid,text,text) from public, anon;
grant execute on function public.gconnect_admin_review_report(uuid,text,text) to authenticated;
