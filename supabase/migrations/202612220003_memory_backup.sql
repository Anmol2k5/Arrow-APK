begin;
-- Single opt-in sealed snapshot, not cloud-readable memory. Only its owner may see it.
create table public.arrow_memory_backups (
  user_id uuid primary key references auth.users(id) on delete cascade,
  revision uuid not null default gen_random_uuid(),
  envelope text not null check(char_length(envelope) between 40 and 16384
    and envelope ~ '^[A-Za-z0-9+/]+={0,2}$')
);
alter table public.arrow_memory_backups enable row level security;
revoke all on public.arrow_memory_backups from public,anon,authenticated;
grant select,insert,delete on public.arrow_memory_backups to authenticated;
create policy own_backup on public.arrow_memory_backups for all to authenticated
  using ((select auth.uid())=user_id) with check ((select auth.uid())=user_id);
create function public.arrow_backup_get() returns jsonb language sql stable security invoker set search_path='' as $$
 select jsonb_build_object('revision',revision,'envelope',envelope) from public.arrow_memory_backups where user_id=auth.uid();
$$;
create function public.arrow_backup_create(sealed text) returns uuid language sql security invoker set search_path='' as $$
 insert into public.arrow_memory_backups(user_id,envelope) values(auth.uid(),sealed) returning revision;
$$;
create function public.arrow_backup_delete(expected uuid) returns boolean language sql security invoker set search_path='' as $$
 with removed as (delete from public.arrow_memory_backups where user_id=auth.uid() and revision=expected returning 1) select exists(select 1 from removed);
$$;
revoke all on function public.arrow_backup_get(),public.arrow_backup_create(text),public.arrow_backup_delete(uuid) from public,anon,authenticated;
grant execute on function public.arrow_backup_get(),public.arrow_backup_create(text),public.arrow_backup_delete(uuid) to authenticated;
commit;
