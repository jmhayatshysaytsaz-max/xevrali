-- Restrict profile avatar object reads to the owner's privacy choice.
drop policy if exists "ziruli_users_read_own_profile_avatar" on storage.objects;
drop policy if exists "ziruli_profile_avatar_visibility" on storage.objects;
create policy "ziruli_profile_avatar_visibility" on storage.objects
for select to authenticated
using (
  bucket_id = 'ziruli-media'
  and (storage.foldername(name))[1] = 'profiles'
  and (storage.foldername(name))[2] ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$'
  and exists (
    select 1 from public.profiles p
    where p.id = ((storage.foldername(name))[2])::uuid
      and (
        p.id = (select auth.uid())
        or coalesce(p.privacy->>'profile_photo', 'everyone') = 'everyone'
        or (
          coalesce(p.privacy->>'profile_photo', 'everyone') = 'contacts'
          and exists (
            select 1
            from public.conversations c
            join public.conversation_members mine on mine.conversation_id = c.id
            join public.conversation_members peer on peer.conversation_id = c.id
            where c.kind = 'direct'
              and mine.user_id = (select auth.uid())
              and peer.user_id = p.id
          )
        )
      )
  )
);
