insert into auth.users values ('00000000-0000-0000-0000-000000000001','a@example.com'),('00000000-0000-0000-0000-000000000002','b@example.com');
insert into auth.sessions values ('00000000-0000-0000-0000-000000000003','00000000-0000-0000-0000-000000000001',now()),
 ('00000000-0000-0000-0000-000000000004','00000000-0000-0000-0000-000000000002',now()-interval '1 hour');
set role authenticated;
set arrow_test.claims='{"sub":"00000000-0000-0000-0000-000000000001","session_id":"00000000-0000-0000-0000-000000000003"}';
do $$ begin
  assert public.arrow_get_profile()->>'display_name' is null;
  assert public.arrow_edit_profile('A','hi')->>'locale'='hi';
  assert public.arrow_backup_get() is null;
  perform public.arrow_backup_create(repeat('A',40));
  assert public.arrow_backup_get()->>'envelope'=repeat('A',40);
  begin perform public.arrow_backup_create(repeat('B',40));raise exception 'overwrote backup';exception when unique_violation then null; end;
  assert not public.arrow_backup_delete('00000000-0000-0000-0000-000000000099');
  begin perform public.arrow_erase_account('b@example.com'); raise exception 'wrong email accepted'; exception when insufficient_privilege then null; end;
end; $$;
set arrow_test.claims='{"sub":"00000000-0000-0000-0000-000000000002","session_id":"00000000-0000-0000-0000-000000000004"}';
do $$ begin
  assert (select count(*) from public.arrow_profiles)=0;
  assert public.arrow_backup_get() is null;
  perform public.arrow_backup_create(repeat('B',40));
  assert public.arrow_backup_delete((public.arrow_backup_get()->>'revision')::uuid);
  assert public.arrow_edit_profile('B','en')->>'display_name'='B';
  begin perform public.arrow_erase_account('b@example.com'); raise exception 'stale session accepted'; exception when insufficient_privilege then null; end;
end; $$;
set role anon;
do $$ begin
  begin perform public.arrow_get_profile(); raise exception 'guest profile read'; exception when insufficient_privilege then null; end;
  begin perform public.arrow_erase_account('a@example.com'); raise exception 'guest deletion'; exception when insufficient_privilege then null; end;
end; $$;
set role authenticated;
set arrow_test.claims='{"sub":"00000000-0000-0000-0000-000000000001","session_id":"00000000-0000-0000-0000-000000000003"}';
do $$ begin assert public.arrow_erase_account('a@example.com'); end; $$;
reset role;
do $$ begin
  assert (select count(*) from public.arrow_memory_backups)=0;
  assert (select count(*) from auth.users)=1;
  assert (select count(*) from public.arrow_profiles)=1;
  assert (select display_name from public.arrow_profiles)='B';
end; $$;
