#!/usr/bin/env bash
# JDK 17 build tool only. Paths/postconditions are strict; no network or Android services.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
jar=${1:?give actual release AAR classes.jar}; rules=${2:-"$root/qa/brain/release-paths.tsv"}
d=$(mktemp -d); trap 'rm -rf -- "$d"' EXIT
option=(--add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED)
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" "${option[@]}" -d "$d" "$root/qa/brain/ReleaseBrainPaths.java"
"${JAVA_HOME:+$JAVA_HOME/bin/}java" "${option[@]}" -cp "$d" ReleaseBrainPaths "$jar" "$rules"
