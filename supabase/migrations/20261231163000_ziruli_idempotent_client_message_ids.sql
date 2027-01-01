-- Idempotency key prevents duplicate delivery when the app is interrupted after server acceptance.
alter table public.messages
  add column if not exists client_message_id uuid;

create unique index if not exists messages_sender_client_message_id_uidx
  on public.messages(sender_id, client_message_id);
