-- New message and media payloads are transported through ephemeral Realtime Broadcast.
-- Keep read access to legacy history, but stop creating or modifying persistent message rows
-- and stop uploading new media objects to Supabase Storage.

drop policy if exists "members send own messages" on public.messages;
drop policy if exists "authors edit own messages" on public.messages;
drop policy if exists "members add attachment metadata" on public.message_attachments;
drop policy if exists "ziruli members upload conversation media" on storage.objects;
