#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
report="$(realpath -m "${1:?Pass a report directory}")"
mkdir -p "$report"
cd "$root"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
android="${ARROW_DEVICE_ANDROID_JAR:-${ANDROID_HOME:-}/platforms/android-37/android.jar}"
test -f "$android"
if [[ -n "${ARROW_DEVICE_KOTLINC:-}" ]]; then
  k="$ARROW_DEVICE_KOTLINC"
else
  bash scripts/ci/fetch-locked-test-tool.sh 1adb6f1a5845ba0aa5a59e412e44c8e405236b957de1a9683619f1dca3b16932 "$work/kotlin.zip" \
    'https://github.com/JetBrains/kotlin/releases/download/v2.2.0/kotlin-compiler-2.2.0.zip' \
    'https://cache-redirector.jetbrains.com/github.com/JetBrains/kotlin/releases/download/v2.2.0/kotlin-compiler-2.2.0.zip'
  unzip -q "$work/kotlin.zip" -d "$work"
  k="$work/kotlinc/bin/kotlinc"
fi
native=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk
"$k" -jvm-target 17 -cp "$android" -include-runtime -d "$work/device-tests.jar" \
  "$native"/{AgentPlan,AgentScreenPolicy,AgentScreen,AgentBuddyProof,AgentBuddyScreen,AgentGuideLabels,DeviceEngineTypes,DeviceScreenProjection,DeviceScreenObservation,DeviceActionExecutor,DeviceActionPolicy,DeviceActionVerifier,DeviceAppTools,DeviceIntentReview,DeviceVisualGuard}.kt \
  mobile/tests/{DeviceScreenProjectionTest,DeviceActionExecutorContractTest,DeviceAppToolsTest,DeviceActionVerifierTest,DeviceEngineSafetyTest,DeviceEngineSafetyIntegratedTest,DeviceVisualGuardTest}.kt
for t in DeviceScreenProjectionTest DeviceActionExecutorContractTest DeviceAppToolsTest DeviceActionVerifierTest DeviceEngineSafetyTest DeviceEngineSafetyIntegratedTest DeviceVisualGuardTest; do
  java -ea -cp "$work/device-tests.jar:$android" "dev.arrow.apk.${t}Kt"
done 2>&1 | tee "$report/device-engine-native.log"
