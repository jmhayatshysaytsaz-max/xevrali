# GConnect admin moderation setup

The moderation workflow is implemented with a server-side allowlist. The Android app does not decide who is an administrator; the Supabase RPC checks the authenticated user's UUID against `public.gconnect_admins`.

## Enable the first administrator

The migration intentionally creates the allowlist empty. This prevents every signed-in account from receiving moderator access by default.

In the Supabase SQL Editor for project `nbnymappdkxwtmyeheyu`, replace the email below with the exact email address of the account that already signs in to GConnect, then run:

```sql
insert into public.gconnect_admins (user_id, role, active)
select id, 'super_admin', true
from auth.users
where lower(email) = lower('YOUR_EXISTING_SIGN_IN_EMAIL')
on conflict (user_id) do update
set role = 'super_admin', active = true;
```

Check that exactly one intended account was added:

```sql
select a.user_id, u.email, a.role, a.active
from public.gconnect_admins a
join auth.users u on u.id = a.user_id;
```

Do not add a public signup path for administrators. Only a trusted project owner should edit this allowlist from the Supabase SQL Editor.

## Moderation behavior

- The admin queue supports open, reviewing, closed, rejected, and all reports.
- A moderator can move a report to reviewing, close it, or reject it.
- Optional admin notes and reviewer/time metadata are stored on the report.
- All reads and state changes go through security-definer RPCs that verify the authenticated admin allowlist.
- The allowlist table has RLS enabled and no client-facing table grants or policies.
- Non-admin users cannot read the moderation queue or change report status through these RPCs.

The first administrator must be explicitly enabled before the admin-only button appears in the Android app. The app must be restarted or its account screen reloaded after the allowlist change.
