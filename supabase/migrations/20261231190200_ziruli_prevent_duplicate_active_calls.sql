create unique index if not exists ziruli_one_active_call_per_pair
on public.ziruli_calls (least(caller_id, callee_id), greatest(caller_id, callee_id))
where status in ('ringing','accepted');
