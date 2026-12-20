#!/usr/bin/env bash
set -euo pipefail
here=$(cd -- "$(dirname -- "$0")" && pwd)
tmp=$(mktemp -d); trap 'rm -rf -- "$tmp"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$tmp" \
  "$here/src/com/arrowcompanion/fixture/ObservationGate.java" "$here/tests/com/arrowcompanion/fixture/ObservationGateTest.java" \
  "$here/../mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/CooperativeReceipt.java" \
  "$here/tests/dev/arrow/apk/CooperativeReceiptTest.java"
java -ea -cp "$tmp" com.arrowcompanion.fixture.ObservationGateTest
java -ea -cp "$tmp" dev.arrow.apk.CooperativeReceiptTest
