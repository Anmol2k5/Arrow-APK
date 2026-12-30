#!/usr/bin/env bash
# JDK 17 build tool only. Paths/postconditions are strict; no network or Android services.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
jar=${1:?give actual release AAR classes.jar}
d=$(mktemp -d); trap 'rm -rf -- "$d"' EXIT
if [[ $# -ge 2 ]]; then rules=$2; else
  rules="$d/required.tsv"
  # All of these are required. Missing suites or duplicate predicate IDs fail closed.
  cat "$root"/qa/brain/{release-paths,v4-memory-paths,v4-paths,v5-paths,v6-paths,v8-paths,v12-paths,overnight-paths,providers/reviewed-provider-paths}.tsv >"$rules"
fi
option=(--add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED)
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" "${option[@]}" -d "$d" "$root/qa/brain/ReleaseBrainPaths.java"
"${JAVA_HOME:+$JAVA_HOME/bin/}java" "${option[@]}" -cp "$d" ReleaseBrainPaths "$jar" "$rules"
