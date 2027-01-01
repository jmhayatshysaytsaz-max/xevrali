-- Allow group administrators to replace/remove group avatar objects uploaded by another admin.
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
      or case
        when storage.filename(name) like 'group_avatar_%'
          then private.is_conversation_admin(c.id)
        else case coalesce((storage.foldername(name))[3],'')
          when 'image' then c.group_allow_media and c.group_allow_images
            and not exists (
              select 1 from public.member_restrictions mr
              where mr.conversation_id=c.id and mr.user_id=(select auth.uid())
                and (mr.expires_at is null or mr.expires_at>now())
                and (not mr.can_send_media or not mr.can_send_images)
            )
          when 'video' then c.group_allow_media and c.group_allow_videos
            and not exists (
              select 1 from public.member_restrictions mr
              where mr.conversation_id=c.id and mr.user_id=(select auth.uid())
                and (mr.expires_at is null or mr.expires_at>now())
                and (not mr.can_send_media or not mr.can_send_videos)
            )
          when 'voice' then c.group_allow_media and c.group_allow_voice_messages
            and not exists (
              select 1 from public.member_restrictions mr
              where mr.conversation_id=c.id and mr.user_id=(select auth.uid())
                and (mr.expires_at is null or mr.expires_at>now())
                and (not mr.can_send_media or not mr.can_send_voice_messages)
            )
          when 'audio' then c.group_allow_media
            and not exists (
              select 1 from public.member_restrictions mr
              where mr.conversation_id=c.id and mr.user_id=(select auth.uid())
                and (mr.expires_at is null or mr.expires_at>now())
                and not mr.can_send_media
            )
          when 'file' then c.group_allow_files
            and not exists (
              select 1 from public.member_restrictions mr
              where mr.conversation_id=c.id and mr.user_id=(select auth.uid())
                and (mr.expires_at is null or mr.expires_at>now())
                and not mr.can_send_files
            )
          else (c.group_allow_media or c.group_allow_files)
        end
      end
    )
  )
);

drop policy if exists "ziruli users delete own conversation media" on storage.objects;
create policy "ziruli users delete own conversation media" on storage.objects
for delete to authenticated
using (
  bucket_id='ziruli-media'
  and (
    (storage.foldername(name))[2]=(select auth.uid())::text
    or (
      storage.filename(name) like 'group_avatar_%'
      and case
        when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
          then private.is_conversation_admin(((storage.foldername(name))[1])::uuid)
        else false
      end
    )
  )
  and case
    when (storage.foldername(name))[1] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      then private.is_conversation_member(((storage.foldername(name))[1])::uuid)
    else false
  end
);
