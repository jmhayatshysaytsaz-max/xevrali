
create index if not exists conversation_invites_created_by_idx on public.conversation_invites(created_by);
create index if not exists conversation_preferences_user_id_idx on public.conversation_preferences(user_id);
create index if not exists conversations_created_by_idx on public.conversations(created_by);
create index if not exists member_restrictions_restricted_by_idx on public.member_restrictions(restricted_by);
create index if not exists member_restrictions_user_id_idx on public.member_restrictions(user_id);
create index if not exists message_attachments_message_id_idx on public.message_attachments(message_id);
create index if not exists message_attachments_uploaded_by_idx on public.message_attachments(uploaded_by);
create index if not exists message_reactions_user_id_idx on public.message_reactions(user_id);
create index if not exists messages_forwarded_from_id_idx on public.messages(forwarded_from_id);
create index if not exists messages_reply_to_id_idx on public.messages(reply_to_id);
create index if not exists poll_options_message_id_idx on public.poll_options(message_id);
create index if not exists poll_votes_user_id_idx on public.poll_votes(user_id);
create index if not exists user_blocks_blocked_id_idx on public.user_blocks(blocked_id);
create index if not exists user_reports_conversation_id_idx on public.user_reports(conversation_id);
create index if not exists user_reports_message_id_idx on public.user_reports(message_id);
create index if not exists user_reports_reported_user_id_idx on public.user_reports(reported_user_id);
create index if not exists user_reports_reviewed_by_idx on public.user_reports(reviewed_by);

drop policy if exists "ziruli profile owner can update privacy" on public.profiles;
