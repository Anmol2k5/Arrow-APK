-- Account identity is managed by Supabase Auth; no guest data is automatically migrated.
create table public.arrow_profiles (
  user_id uuid primary key references auth.users (id) on delete cascade,
  display_name text check (char_length(display_name) <= 80),
  locale text check (locale in ('en', 'hi', 'hinglish'))
);
alter table public.arrow_profiles enable row level security;
revoke all on public.arrow_profiles from public, anon, authenticated;
grant select, insert, update, delete on public.arrow_profiles to authenticated;
create policy arrow_profiles_own on public.arrow_profiles for all to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);
