-- Replace the original one-pair constraint with one row per SDP negotiation round.
alter table public.ziruli_group_call_links
  drop constraint if exists ziruli_group_call_link_unique_pair;

create unique index if not exists ziruli_group_call_links_round_uidx
  on public.ziruli_group_call_links(call_id,caller_id,callee_id,negotiation_round);
