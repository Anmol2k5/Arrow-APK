#!/usr/bin/env bash
# Run as a non-root user with PostgreSQL binaries in PATH.
# Never connects to a pre-existing Supabase project or local cluster.
set -euo pipefail
work="$(mktemp -d)"
cleanup(){ if [[ -s "$work/data/postmaster.pid" ]]; then pg_ctl -D "$work/data" -m fast -w stop >/dev/null; fi; rm -rf -- "$work"; }
trap cleanup EXIT
initdb -D "$work/data" --auth-local=trust --auth-host=reject >/dev/null
pg_ctl -D "$work/data" -o "-h '' -k '$work'" -w start >/dev/null
for file in qa/account/fixtures.sql supabase/migrations/*.sql qa/account/verify.sql; do
  psql -X -h "$work" -d postgres -v ON_ERROR_STOP=1 -f "$file"
done
