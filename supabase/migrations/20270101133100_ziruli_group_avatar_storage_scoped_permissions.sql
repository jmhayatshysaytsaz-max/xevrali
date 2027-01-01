-- Enforce change_group_photo on direct Storage operations too.
create or replace function private.guard_ziruli_group_avatar_storage_permissions()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_name text;
  v_bucket text;
  v_conversation_text text;
  v_conversation_id uuid;
  v_actor uuid := auth.uid();
begin
  v_name := case when tg_op='DELETE' then old.name else new.name end;
  v_bucket := case when tg_op='DELETE' then old.bucket_id else new.bucket_id end;
  if v_bucket<>'ziruli-media' or coalesce(storage.filename(v_name),'') not like 'group_avatar_%' then
    if tg_op='DELETE' then return old; else return new; end if;
  end if;
  if v_actor is null then
    if tg_op='DELETE' then return old; else return new; end if;
  end if;
  v_conversation_text := (storage.foldername(v_name))[1];
  if v_conversation_text !~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
    raise exception 'ZIRULI_GROUP_AVATAR_INVALID_KEY';
  end if;
  v_conversation_id := v_conversation_text::uuid;
  if not private.has_ziruli_group_permission(v_conversation_id,v_actor,'change_group_photo') then
    raise exception 'ZIRULI_ADMIN_PERMISSION_CHANGE_GROUP_PHOTO';
  end if;
  if tg_op='DELETE' then return old; else return new; end if;
end;
$$;

drop trigger if exists ziruli_group_avatar_storage_permission on storage.objects;
create trigger ziruli_group_avatar_storage_permission
before insert or delete on storage.objects
for each row
execute function private.guard_ziruli_group_avatar_storage_permissions();
