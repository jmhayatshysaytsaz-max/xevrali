create or replace function public.generate_ziruli_public_code()
returns text
language plpgsql
security definer
set search_path = ''
as $function$
declare
  candidate text;
begin
  if auth.uid() is null then
    raise exception 'Authentication required';
  end if;

  loop
    candidate := lpad((10000000 + floor(random() * 90000000)::bigint)::text, 8, '0');
    exit when not exists (
      select 1 from public.profiles p where p.public_code = candidate
    );
  end loop;

  return candidate;
end;
$function$;

revoke all on function public.generate_ziruli_public_code() from public, anon;
grant execute on function public.generate_ziruli_public_code() to authenticated;
