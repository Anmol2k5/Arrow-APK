-- Apply only in Arrow's dedicated Supabase project. No service-role client key.
begin;
create function public.arrow_get_profile() returns jsonb
language sql stable security invoker set search_path = '' as $$
  select jsonb_build_object('display_name', p.display_name, 'locale', p.locale)
  from (select auth.uid() as uid) as u left join public.arrow_profiles p on p.user_id=u.uid
  where u.uid is not null;
$$;

create function public.arrow_edit_profile(display_label text, preferred_locale text)
returns jsonb language plpgsql security invoker set search_path = '' as $$
declare profile public.arrow_profiles;
begin
  if auth.uid() is null then raise insufficient_privilege; end if;
  if display_label is not null and (display_label <> trim(display_label)
    or display_label = '' or char_length(display_label)>80 or display_label ~ '[[:cntrl:]]')
    then raise invalid_parameter_value; end if;
  insert into public.arrow_profiles(user_id,display_name,locale)
    values(auth.uid(),display_label,preferred_locale)
    on conflict(user_id) do update set display_name=excluded.display_name, locale=excluded.locale
    returning * into profile;
  return jsonb_build_object('display_name',profile.display_name,'locale',profile.locale);
end; $$;

-- Dedicated, non-API schema; caller supplies no user ID. Refreshed access
-- tokens do not make an old login recent. A missing/revoked session fails closed.
create schema if not exists arrow_private;
revoke all on schema arrow_private from public, anon, authenticated;
grant usage on schema arrow_private to authenticated;
create function arrow_private.erase_current_account(confirm_email text)
returns boolean language plpgsql security definer set search_path = '' as $$
declare current_id uuid := auth.uid();
begin
  if current_id is null or not exists (
    select 1 from auth.sessions s join auth.users u on u.id=s.user_id
    where s.user_id=current_id and s.id=(auth.jwt()->>'session_id')::uuid
      and s.created_at between now()-interval '5 minutes' and now()
      and lower(trim(confirm_email))=lower(u.email)
  ) then raise insufficient_privilege; end if;
  delete from auth.users where id=current_id;
  return found;
end; $$;

create function public.arrow_erase_account(confirm_email text)
returns boolean language sql security invoker set search_path = '' as $$
  select arrow_private.erase_current_account(confirm_email);
$$;
revoke all on function public.arrow_get_profile(), public.arrow_edit_profile(text,text),
  public.arrow_erase_account(text), arrow_private.erase_current_account(text) from public, anon, authenticated;
grant execute on function public.arrow_get_profile(), public.arrow_edit_profile(text,text),
  public.arrow_erase_account(text), arrow_private.erase_current_account(text) to authenticated;
commit;
