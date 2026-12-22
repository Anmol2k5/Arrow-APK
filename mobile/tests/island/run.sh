#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../../.." && pwd)"
classes="$(mktemp -d)"
trap 'rm -rf -- "$classes"' EXIT
compiler=(java -m jdk.compiler/com.sun.tools.javac.Main)
if command -v javac >/dev/null; then compiler=(javac); fi
"${compiler[@]}" -source 17 -target 17 -d "$classes" \
  "$root/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/ArrowIslandSessions.java" \
  "$root/mobile/tests/island/IslandSessionTest.java"
java -ea -cp "$classes" dev.arrow.apk.IslandSessionTest
"${compiler[@]}" -source 17 -target 17 -d "$classes" \
  "$root/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/JoyrideGate.java" \
  "$root/mobile/tests/island/JoyrideGateTest.java"
java -ea -cp "$classes" dev.arrow.apk.JoyrideGateTest
