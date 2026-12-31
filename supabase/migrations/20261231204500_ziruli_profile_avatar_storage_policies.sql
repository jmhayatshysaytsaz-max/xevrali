-- Permit each signed-in user to manage only their own avatar objects
-- inside the existing private ziruli-media bucket.
drop policy if exists "ziruli_users_upload_own_profile_avatar" on storage.objects;
create policy "ziruli_users_upload_own_profile_avatar"
on storage.objects for insert to authenticated
with check (
  bucket_id = 'ziruli-media'
  and (storage.foldername(name))[1] = 'profiles'
  and (storage.foldername(name))[2] = auth.uid()::text
);

drop policy if exists "ziruli_users_read_own_profile_avatar" on storage.objects;
create policy "ziruli_users_read_own_profile_avatar"
on storage.objects for select to authenticated
using (
  bucket_id = 'ziruli-media'
  and (storage.foldername(name))[1] = 'profiles'
  and (storage.foldername(name))[2] = auth.uid()::text
);
