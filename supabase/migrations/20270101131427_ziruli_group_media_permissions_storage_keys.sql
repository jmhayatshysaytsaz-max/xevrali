-- Fine-grained group media controls and safe Storage key routing.
alter table public.conversations
  add column if not exists group_allow_images boolean not null default true,
  add column if not exists group_allow_videos boolean not null default true,
  add column if not exists group_allow_voice_messages boolean not null default true,
  add column if not exists group_allow_group_video_calls boolean not null default false;

alter table public.member_restrictions
  add column if not exists can_send_images boolean not null default true,
  add column if not exists can_send_videos boolean not null default true,
  add column if not exists can_send_voice_messages boolean not null default true;

create or replace function private.enforce_ziruli_member_restrictions()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  conversation_kind text;
  allow_messages boolean;
  allow_media boolean;
  allow_files boolean;
  allow_images boolean;
  allow_videos boolean;
  allow_voice boolean;
  restriction_row public.member_restrictions%rowtype;
  is_file boolean := false;
  is_media boolean := false;
  is_image boolean := false;
  is_video boolean := false;
  is_voice boolean := false;
  has_link boolean := false;
begin
  select c.kind,c.group_allow_messages,c.group_allow_media,c.group_allow_files,
         c.group_allow_images,c.group_allow_videos,c.group_allow_voice_messages
    into conversation_kind,allow_messages,allow_media,allow_files,
         allow_images,allow_videos,allow_voice
  from public.conversations c
  where c.id=new.conversation_id;

  if conversation_kind is distinct from 'group' then
    return new;
  end if;

  is_file := new.message_type in ('file','document');
  is_image := new.message_type = 'image';
  is_video := new.message_type = 'video';
  is_voice := new.message_type = 'voice';
  is_media := new.message_type in ('image','video','audio','voice','media');
  has_link := coalesce(new.body,'') ~* '(https?://|www[.])';

  if not coalesce(allow_messages,true)
     and new.message_type not in ('file','document','image','video','audio','voice','media','system') then
    raise exception 'ZIRULI_GROUP_MESSAGES_DISABLED';
  end if;
  if is_media and not coalesce(allow_media,true) then
    raise exception 'ZIRULI_GROUP_MEDIA_DISABLED';
  end if;
  if is_image and not coalesce(allow_images,true) then
    raise exception 'ZIRULI_GROUP_IMAGES_DISABLED';
  end if;
  if is_video and not coalesce(allow_videos,true) then
    raise exception 'ZIRULI_GROUP_VIDEOS_DISABLED';
  end if;
  if is_voice and not coalesce(allow_voice,true) then
    raise exception 'ZIRULI_GROUP_VOICE_MESSAGES_DISABLED';
  end if;
  if is_file and not coalesce(allow_files,true) then
    raise exception 'ZIRULI_GROUP_FILES_DISABLED';
  end if;

  select mr.* into restriction_row
  from public.member_restrictions mr
  where mr.conversation_id=new.conversation_id
    and mr.user_id=new.sender_id
    and (mr.expires_at is null or mr.expires_at>now())
  order by mr.created_at desc limit 1;

  if not found then return new; end if;
  if not restriction_row.can_send_messages then raise exception 'ZIRULI_RESTRICTED_MESSAGES'; end if;
  if is_media and not restriction_row.can_send_media then raise exception 'ZIRULI_RESTRICTED_MEDIA'; end if;
  if is_image and not restriction_row.can_send_images then raise exception 'ZIRULI_RESTRICTED_IMAGES'; end if;
  if is_video and not restriction_row.can_send_videos then raise exception 'ZIRULI_RESTRICTED_VIDEOS'; end if;
  if is_voice and not restriction_row.can_send_voice_messages then raise exception 'ZIRULI_RESTRICTED_VOICE_MESSAGES'; end if;
  if is_file and not restriction_row.can_send_files then raise exception 'ZIRULI_RESTRICTED_FILES'; end if;
  if has_link and not restriction_row.can_send_links then raise exception 'ZIRULI_RESTRICTED_LINKS'; end if;

  return new;
end;
$$;

-- New media object keys use {conversation}/{user}/{kind}/{filename}.
-- Legacy {conversation}/{user}/{filename} keys remain readable and deletable.
drop policy if exists "ziruli members read conversation media" on storage.objects;
create policy "ziruli members read conversation media" on storage.objects
for select to authenticated
using (
  bucket_id='ziruli-media'
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      then private.is_conversation_member(((storage.foldername(name))[1])::uuid)
    else false
  end
);

drop policy if exists "ziruli members upload conversation media" on storage.objects;
create policy "ziruli members upload conversation media" on storage.objects
for insert to authenticated
with check (
  bucket_id='ziruli-media'
  and array_length(storage.foldername(name),1)>=2
  and (storage.foldername(name))[2]=(select auth.uid())::text
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      then private.is_conversation_member(((storage.foldername(name))[1])::uuid)
    else false
  end
  and exists (
    select 1 from public.conversations c
    where c.id = case
      when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
        then ((storage.foldername(name))[1])::uuid
      else null
    end
    and (
      c.kind <> 'group'
      or case coalesce((storage.foldername(name))[3],'')
        when 'image' then c.group_allow_media and c.group_allow_images
        when 'video' then c.group_allow_media and c.group_allow_videos
        when 'voice' then c.group_allow_media and c.group_allow_voice_messages
        when 'audio' then c.group_allow_media
        when 'file' then c.group_allow_files
        else (c.group_allow_media or c.group_allow_files)
      end
    )
  )
);

drop policy if exists "ziruli users delete own conversation media" on storage.objects;
create policy "ziruli users delete own conversation media" on storage.objects
for delete to authenticated
using (
  bucket_id='ziruli-media'
  and (storage.foldername(name))[2]=(select auth.uid())::text
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      then private.is_conversation_member(((storage.foldername(name))[1])::uuid)
    else false
  end
);
