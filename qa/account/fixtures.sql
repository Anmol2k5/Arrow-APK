-- Disposable, empty test DB only: never apply to a managed Supabase project.
create role anon;
create role authenticated;
create schema auth;
create table auth.users(id uuid primary key,email text not null);
create table auth.sessions(id uuid primary key,user_id uuid references auth.users on delete cascade,created_at timestamptz not null);
create function auth.jwt() returns jsonb language sql stable as $$ select nullif(current_setting('arrow_test.claims',true),'')::jsonb $$;
create function auth.uid() returns uuid language sql stable as $$ select (auth.jwt()->>'sub')::uuid $$;
grant usage on schema auth, public to authenticated;
