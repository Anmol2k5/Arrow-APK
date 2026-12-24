#!/usr/bin/env bash
# Android public stubs are used only to resolve framework symbols. The test
# exercises the real gate with a deterministic native-call counter, not a device.
set -euo pipefail
: "${ANDROID_JAR:?Provide a path to public Android SDK 34+ android.jar}"
: "${KOTLINC:=kotlinc}"
root="$(cd "$(dirname "$0")/../.." && pwd)"
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
cd "$root"
src=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk
"$KOTLINC" -jvm-target 17 -cp "$ANDROID_JAR" -include-runtime -d "$out/tests.jar" \
  "$src"/{AgentPlan,AgentScreenPolicy,DeviceEngineTypes,DeviceScreenProjection,DeviceScreenObservation,DeviceActionExecutor,AgentScreen,AgentBuddyProof,AgentBuddyScreen,AgentGuideLabels}.kt \
  mobile/tests/DeviceActionExecutorContractTest.kt
java -ea -cp "$out/tests.jar:$ANDROID_JAR" dev.arrow.apk.DeviceActionExecutorContractTestKt
