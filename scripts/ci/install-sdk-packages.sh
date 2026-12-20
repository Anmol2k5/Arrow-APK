#!/usr/bin/env bash
# sdkmanager keeps completed installs. A retry can resume after a flaky mirror.
set -euo pipefail
manager="${1:?sdkmanager required}"
shift
for attempt in 1 2 3; do
  if "$manager" --sdk_root="${ANDROID_HOME:?}" --install "$@"; then exit 0; fi
  echo "Android SDK install attempt $attempt failed for $*" >&2
  if (( attempt < 3 )); then sleep "$((attempt * 5))"; fi
done
echo "::error::Android SDK install failed after three attempts for $*" >&2
exit 1
