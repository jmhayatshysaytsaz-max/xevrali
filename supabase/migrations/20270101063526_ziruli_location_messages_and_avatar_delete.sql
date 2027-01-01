ALTER TABLE public.messages
  DROP CONSTRAINT IF EXISTS messages_message_type_check;

ALTER TABLE public.messages
  ADD CONSTRAINT messages_message_type_check
  CHECK (
    message_type = ANY (
      ARRAY['text','image','video','audio','voice','file','system','poll','location']::text[]
    )
  );

DROP POLICY IF EXISTS "ziruli_users_delete_own_profile_avatar" ON storage.objects;
CREATE POLICY "ziruli_users_delete_own_profile_avatar"
ON storage.objects
FOR DELETE
TO authenticated
USING (
  bucket_id = 'ziruli-media'
  AND (storage.foldername(name))[1] = 'profiles'
  AND (storage.foldername(name))[2] = (SELECT auth.uid())::text
);

UPDATE storage.buckets
SET allowed_mime_types = ARRAY(
  SELECT DISTINCT mime_type
  FROM unnest(
    COALESCE(allowed_mime_types, ARRAY[]::text[]) ||
    ARRAY[
      'image/heic','image/heif',
      'video/quicktime','video/3gpp',
      'audio/aac','audio/wav','audio/x-wav','audio/flac',
      'application/msword',
      'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      'application/vnd.ms-excel',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      'application/vnd.ms-powerpoint',
      'application/vnd.openxmlformats-officedocument.presentationml.presentation',
      'text/csv'
    ]::text[]
  ) AS mime_type
)
WHERE id = 'ziruli-media';
