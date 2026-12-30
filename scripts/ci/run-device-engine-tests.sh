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
# Android's public android.jar has throwing stubs; run org.json assertions against the
# same pinned Android JSON implementation used by run-arrow-tests, not platform stubs.
json_path=com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar
bash scripts/ci/fetch-locked-test-tool.sh dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79 "$work/android-json.jar" \
  "https://maven-central.storage-download.googleapis.com/maven2/$json_path" "https://repo.maven.apache.org/maven2/$json_path"
native=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk
# Compile the real in-process Stop epoch source (no Android stubs or fake owner).
javac -source 17 -target 17 -d "$work/java" "$native/ArrowIslandSessions.java"
"$k" -jvm-target 17 -cp "$work/android-json.jar:$android:$work/java" -include-runtime -d "$work/device-tests.jar" \
  "$native"/{AgentPlan,AgentActionProof,AgentMapsRoute,AgentScreenPolicy,AgentScreen,AgentBuddyProof,AgentBuddyScreen,AgentGuideLabels,AgentRoute,AgentRouteClient,AgentBrain,AgentRuntime,DeviceBrain,BuddyVoiceChoice,NavigationJourney,AgentPlanning,AgentDocument,AgentApi,ChatGptProtocol,DeviceEngineTypes,DeviceScreenProjection,DeviceScreenObservation,DeviceActionExecutor,DeviceScrollSearch,DeviceActionPolicy,DeviceActionVerifier,DeviceAppTools,DeviceVoiceLaunch,DeviceIntentReview,NativePickerReturn,DeviceVisualGuard}.kt \
  mobile/tests/{DeviceScreenProjectionTest,DeviceActionExecutorContractTest,DeviceScrollSearchTest,DeviceOwnedSearchTest,AgentMapsRouteTest,DeviceAppToolsTest,NativePickerReturnTest,DeviceActionVerifierTest,DeviceEngineSafetyTest,DeviceEngineSafetyIntegratedTest,DeviceVisualGuardTest,PhonePlanningConsentTest,AgentRuntimeTest,AgentApiTest}.kt \
  qa/brain-v4/{HeldOutNavigation,HeldOutProposals}.kt qa/brain-v5/HeldOutLive.kt qa/brain-v12/{RuntimeBoundaries,RuntimeStopEpoch}.kt
for t in DeviceScreenProjectionTest DeviceActionExecutorContractTest DeviceScrollSearchTest DeviceOwnedSearchTest AgentMapsRouteTest DeviceAppToolsTest NativePickerReturnTest DeviceActionVerifierTest DeviceEngineSafetyTest DeviceEngineSafetyIntegratedTest DeviceVisualGuardTest PhonePlanningConsentTest AgentRuntimeTest AgentApiTest; do
  java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" "dev.arrow.apk.${t}Kt"
done 2>&1 | tee "$report/device-engine-native.log"

# CPU/JVM synthetic screens, not real app, speech or live inference execution.
java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" \
  dev.arrow.apk.HeldOutNavigationKt >"$report/v4-heldout.tsv"
java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" dev.arrow.apk.HeldOutNavigationKt --runtime-novel | tee "$report/buddy-new-destinations.log"
python3 qa/brain-v4/summarize.py "$report/v4-heldout.tsv" | tee "$report/v4-heldout-summary.json"
java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" \
  dev.arrow.apk.HeldOutProposalsKt | tee "$report/v4-heldout-proposals.log"

# Exercise fixture truth model separately; this is not an agent result or an on-device test.
javac --release 17 -d "$work/java" qa/brain-v4/fixture/{Board,BoardTest}.java
java -ea -cp "$work/java" dev.arrow.qa.holdout.BoardTest | tee "$report/v4-fixture-board.log"

# Additional seeded V5 multi-turn cohort. Never pool its denominators with the V4 comparison.
java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" \
  dev.arrow.apk.HeldOutLiveKt | tee "$report/v5-live-continuation.log"

python3 -B -m unittest discover -s qa/brain-v5 -p "test_*.py" -v 2>&1 | tee "$report/v5-evidence-checks.log"

# Separate production runtime boundary corpus. Never merge these cases into older benchmark denominators.
java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" \
  dev.arrow.apk.RuntimeBoundariesKt | tee "$report/v12-runtime-boundaries.tsv"
python3 qa/brain-v12/report.py "$report/v12-runtime-boundaries.tsv" | tee "$report/v12-runtime-summary.json"
python3 -B -m unittest discover -s qa/brain-v12 -p 'test_*.py' -v 2>&1 | tee "$report/v12-evidence-checks.log"
java -ea -cp "$work/device-tests.jar:$work/android-json.jar:$android:$work/java" \
  dev.arrow.apk.RuntimeStopEpochKt | tee "$report/v12-stop.log"
