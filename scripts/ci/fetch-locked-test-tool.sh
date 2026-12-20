#!/usr/bin/env bash
# Fetch an exact public test dependency. A warm cache is always hashed before use.
set -euo pipefail
sha="${1:?expected sha256}" dest="${2:?output file}"; shift 2
[[ "$sha" =~ ^[0-9a-f]{64}$ && $# -gt 0 ]] || exit 2
for url in "$@"; do [[ "$url" == https://* ]] || exit 2; done
cache="${ARROW_TEST_TOOL_CACHE:-${TMPDIR:-/tmp}/arrow-public-test-tools}"
mkdir -p "$cache"
entry="$cache/$sha"
verify() { printf '%s  %s\n' "$sha" "$1" | sha256sum --check --status; }
if [[ -f "$entry" ]] && verify "$entry"; then
  cp -- "$entry" "$dest"; exit 0
fi
tmp="$(mktemp "$cache/incoming.XXXXXXXX")"; trap 'rm -f -- "$tmp"' EXIT
for url in "$@"; do
  # Try the next pinned source on HTTP/transport failure; never execute unverified data.
  if ! curl --proto '=https' --proto-redir '=https' --fail --silent --show-error \
      --location --connect-timeout 12 --retry 1 --retry-max-time 25 --max-time 180 \
      "$url" -o "$tmp"; then continue; fi
  if ! verify "$tmp"; then echo 'Pinned test tool digest mismatch; aborting.' >&2; exit 1; fi
  mv -- "$tmp" "$entry"; cp -- "$entry" "$dest"; exit 0
done
echo "Pinned test tool $sha could not be downloaded from its configured sources." >&2
exit 1
