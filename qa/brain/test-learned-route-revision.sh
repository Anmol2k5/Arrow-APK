#!/usr/bin/env bash
# Pure JVM check; does not load the Android service or trigger a workflow.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
w=$(mktemp -d)
trap 'rm -rf "$w"' EXIT
src="$root/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk"
"${ARROW_KOTLINC:-kotlinc}" -jvm-target 17 -include-runtime -d "$w/check.jar" "$src/LearnedRouteRevision.kt" "$root/mobile/tests/LearnedRouteRevisionTest.kt"
java -ea -jar "$w/check.jar"
