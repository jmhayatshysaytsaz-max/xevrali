create or replace function public.gconnect_register_device_token(
  target_user_id uuid,
  target_device_name text,
  target_platform text,
  target_push_token text
) returns boolean
language plpgsql
security definer
set search_path = public, auth, pg_temp
as $function$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Authentication required'; end if;
  if target_user_id is distinct from me then
    raise exception 'Device token can only be registered for the signed-in account';
  end if;
  if target_platform <> 'android' then raise exception 'Unsupported device platform'; end if;
  if target_device_name is null or length(trim(target_device_name)) not between 1 and 100 then
    raise exception 'Device identifier is invalid';
  end if;
  if target_push_token is null or length(target_push_token) not between 20 and 4096 then
    raise exception 'FCM token is invalid';
  end if;

  -- Retire a previous token from this same account/device before rotating it.
  delete from public.gconnect_devices
  where user_id = me
    and device_name = trim(target_device_name)
    and push_token is distinct from target_push_token;

  -- An FCM token identifies one app installation. If it was previously
  -- associated with another account, transfer ownership to this active session.
  insert into public.gconnect_devices(
    user_id, device_name, platform, push_token, last_active_at, revoked_at
  )
  values(
    me, trim(target_device_name), target_platform, target_push_token, now(), null
  )
  on conflict (push_token) where push_token is not null
  do update set
    user_id = excluded.user_id,
    device_name = excluded.device_name,
    platform = excluded.platform,
    last_active_at = now(),
    revoked_at = null;

  return true;
end;
$function$;

revoke all on function public.gconnect_register_device_token(uuid,text,text,text) from public, anon;
grant execute on function public.gconnect_register_device_token(uuid,text,text,text) to authenticated;
