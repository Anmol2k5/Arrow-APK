#!/usr/bin/env bash
set -euo pipefail
report="$(realpath -m "${1:?Pass a test-report directory}")"
mkdir -p "$report"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
(
  cd mobile
  npm run typecheck 2>&1 | tee "$report/typescript.log"
  node --test --test-reporter=tap tests/*.test.mjs 2>&1 | tee "$report/app-tests.tap"
)
python3 -B -m unittest discover -s scripts/ci -p "test_*.py" -v 2>&1 | tee "$report/apk-package-tests.log"
python3 -B -m unittest discover -s vision-relay -v 2>&1 | tee "$report/relay-tests.log"

{
  guide=phone-guide/src/dev/arrow/phone
  javac=(java -m jdk.compiler/com.sun.tools.javac.Main)
  if command -v javac >/dev/null; then javac=(javac); fi
  "${javac[@]}" -source 17 -target 17 -d "$work/java" \
    "$guide"/{GuideCore,OcrSession,GuideProgress,SavedGuideRecipes,ScreenTextTargets,CameraReviewGate}.java \
    phone-guide/tests/{GuideCore,OcrSession,GuideProgress,SavedGuideRecipes,ScreenTextTargets,CameraReviewGate}Test.java
  "${javac[@]}" -source 17 -target 17 -d "$work/java" \
    mobile/modules/arrow-chat-clipboard/android/src/main/java/dev/arrow/apk/clipboard/{ReadingCardSession,TextAttachment}.java \
    mobile/tests/{ReadingCardSession,TextAttachment}Test.java
  java -ea -cp "$work/java" dev.arrow.apk.clipboard.ReadingCardSessionTest
  java -ea -cp "$work/java" dev.arrow.apk.clipboard.TextAttachmentTest
  "${javac[@]}" -source 17 -target 17 -d "$work/java" \
    mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/RealtimeSignals.java \
    mobile/tests/RealtimeSignalsTest.java
  java -ea -cp "$work/java" dev.arrow.apk.RealtimeSignalsTest
  "${javac[@]}" -d "$work/java" mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/AgentMediaPolicy.java mobile/tests/AgentMediaPolicyTest.java
  java -ea -cp "$work/java" dev.arrow.apk.AgentMediaPolicyTest
  "${javac[@]}" -source 17 -target 17 -d "$work/java" mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/CalendarReminderPolicy.java mobile/tests/CalendarReminderPolicyTest.java
  java -ea -cp "$work/java" dev.arrow.apk.CalendarReminderPolicyTest
  "${javac[@]}" -source 17 -target 17 -d "$work/java" mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/ReminderSchedulePolicy.java mobile/tests/ReminderSchedulePolicyTest.java
  java -ea -cp "$work/java" dev.arrow.apk.ReminderSchedulePolicyTest
  "${javac[@]}" -source 17 -target 17 -d "$work/java" \
    fixture-android/src/com/arrowcompanion/fixture/PracticeDraft.java \
    fixture-android/tests/com/arrowcompanion/fixture/PracticeDraftTest.java
  java -ea -cp "$work/java" com.arrowcompanion.fixture.PracticeDraftTest
  for test in GuideCore OcrSession GuideProgress SavedGuideRecipes ScreenTextTargets CameraReviewGate; do
    java -ea -cp "$work/java" "dev.arrow.phone.${test}Test"
  done
} 2>&1 | tee "$report/guide-jvm.log"

{
  jar_path='com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.jar'
  bash scripts/ci/fetch-locked-test-tool.sh \
    dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79 "$work/android-json.jar" \
    "https://maven-central.storage-download.googleapis.com/maven2/$jar_path" \
    "https://repo.maven.apache.org/maven2/$jar_path"
  ARROW_ANDROID_JSON_JAR="$work/android-json.jar" bash phone-guide/tests/vision-transport/run.sh
} 2>&1 | tee "$report/guide-transport.log"
{
  bash scripts/ci/fetch-locked-test-tool.sh \
    1adb6f1a5845ba0aa5a59e412e44c8e405236b957de1a9683619f1dca3b16932 "$work/kotlin.zip" \
    'https://github.com/JetBrains/kotlin/releases/download/v2.2.0/kotlin-compiler-2.2.0.zip' \
    'https://cache-redirector.jetbrains.com/github.com/JetBrains/kotlin/releases/download/v2.2.0/kotlin-compiler-2.2.0.zip'
  unzip -q "$work/kotlin.zip" -d "$work"
  native=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk
  "$work/kotlinc/bin/kotlinc" -jvm-target 17 -cp "$work/android-json.jar" -include-runtime -d "$work/native-tests.jar" \
    "$native"/{BluetoothObservationPolicy,FixtureEngine,AgentBuddyProof,AgentBuddyScreen,AgentGuideLabels,AgentScreenPolicy,AgentPlan,AgentActionProof,AgentTutor,AgentPointerMotion,AgentRoute,AgentChannel,ChannelObjective,AgentBrain,DeviceBrain,NavigationJourney,TabDemonstration,BuddyVoiceChoice,NavigationExchange,DeviceEngineTypes,DeviceActionPolicy,DeviceActionVerifier,DeviceScreenProjection,DeviceScrollSearch,ChatGptProtocol,UniversalSceneGrant,SkillMatchGrant,LearnedRouteRevision}.kt \
    mobile/modules/arrow-drawing-board/android/src/main/java/dev/arrow/apk/drawing/ExportCheck.kt \
    mobile/tests/{BluetoothObservationPolicyTest,DeviceFixtureEngineTest,ExportCheckTest,AgentScreenPolicyTest,AgentPlanTest,AgentActionProofTest,AgentTutorTest,AgentPointerMotionTest,AgentRouteTest,AgentChannelTest,ChannelObjectiveTest,AgentBrainV3Test,AgentBrainTest,DeviceBrainTest,NavigationJourneyTest,TabDemonstrationTest,BuddyVoiceChoiceTest,NavigationExchangeTest,AgentV14RecoveryTest,ChatGptProtocolTest,UniversalSceneGrantTest,SkillMatchGrantTest,LearnedRouteRevisionTest}.kt
  java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -cp "$work/native-tests.jar" -d "$work/java" \
    "$native"/{VoiceLaunchPolicy,WakeCommand,WakeConversation,BuddyRoute,BuddyTaskContext}.java qa/wake/BuddyPipelineTest.java
  java -ea -cp "$work/java:$work/native-tests.jar" dev.arrow.apk.BuddyPipelineTest
  java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -cp "$work/java:$work/native-tests.jar" -d "$work/java" \
    "$native"/{BuddySession,BuddyScene,BuddySceneCue,BuddyOrganizerDraft,BuddySkillRouter}.java qa/brain/LongDialogueCheck.java
  java -ea -cp "$work/java:$work/native-tests.jar:$work/android-json.jar" dev.arrow.apk.LongDialogueCheck | tee "$report/brain-long-dialogue.log"
  java -ea -cp "$work/native-tests.jar" dev.arrow.apk.drawing.ExportCheckTestKt
  for test in BluetoothObservationPolicyTest DeviceFixtureEngineTest AgentScreenPolicyTest AgentPlanTest AgentActionProofTest AgentTutorTest AgentPointerMotionTest AgentRouteTest AgentChannelTest ChannelObjectiveTest AgentBrainV3Test AgentBrainTest DeviceBrainTest NavigationJourneyTest TabDemonstrationTest BuddyVoiceChoiceTest NavigationExchangeTest AgentV14RecoveryTest ChatGptProtocolTest UniversalSceneGrantTest SkillMatchGrantTest LearnedRouteRevisionTest; do
    java -ea -cp "$work/native-tests.jar:$work/android-json.jar" "dev.arrow.apk.${test}Kt"
  done
} 2>&1 | tee "$report/native-policy.log"

# Cooperative fixture pure logic tests are required; do not skip missing sources.
bash fixture-android/test.sh 2>&1 | tee "$report/cooperative-fixture.log"

# Pure foreground-launch grant policy tests; required.
bash phone-guide/tests/voice-launch/run.sh 2>&1 | tee "$report/voice-launch-policy.log"
{
  drawing=mobile/modules/arrow-drawing-board/android/src
  javac=(java -m jdk.compiler/com.sun.tools.javac.Main)
  if command -v javac >/dev/null; then javac=(javac); fi
  "${javac[@]}" -source 17 -target 17 -d "$work/java" \
    "$drawing/main/java/dev/arrow/apk/drawing/BoardGeometry.java" \
    "$drawing/main/java/dev/arrow/apk/drawing/PartMesh.java" \
    "$drawing/main/java/dev/arrow/apk/drawing/Scene3D.java" \
    "$drawing/test/java/dev/arrow/apk/drawing/Scene3DSelfTest.java" \
    "$drawing/test/java/dev/arrow/apk/drawing/BoardGeometrySelfTest.java"
  java -ea -cp "$work/java" dev.arrow.apk.drawing.BoardGeometrySelfTest
  java -ea -cp "$work/java" dev.arrow.apk.drawing.Scene3DSelfTest
} 2>&1 | tee "$report/board-geometry.log"


bash scripts/ci/test-universal-native.sh "$work/android-json.jar" "$report/universal-cpu-showcases" 2>&1 | tee "$report/universal-geometry.log"

# Test actual production components, in addition to the app test runner.
# These Ubuntu packages are public fixture tooling only; none enters the APK.
if [[ "${GITHUB_ACTIONS:-}" == true ]] &&
   { ! command -v ffmpeg >/dev/null ||
     ! (ffmpeg -hide_banner -filters 2>/dev/null | grep -F ' flite ' >/dev/null) ||
     ! command -v rsvg-convert >/dev/null ||
     [[ ! -d /usr/share/icons/Adwaita/symbolic ]]; }; then
  sudo apt-get update -qq
  sudo apt-get install -y -qq ffmpeg librsvg2-bin adwaita-icon-theme
fi
bash qa/wake/test-invariants.sh 2>&1 | tee "$report/wake-invariants.log"
bash qa/wake/test-keyword.sh 2>&1 | tee "$report/wake-acoustic.log"
bash phone-guide/tests/icon-perception/run.sh 2>&1 | tee "$report/icon-perception.log"
bash mobile/tests/island/run.sh 2>&1 | tee "$report/island-native.log"
(cd qa/teaching-component && npm ci --no-audit --no-fund) 2>&1 | tee "$report/component-install.log"
node qa/teaching-component/check-island.cjs 2>&1 | tee "$report/island-product-ui.log"
node qa/teaching-component/check-agent-goal.cjs 2>&1 | tee "$report/phone-agent-product-ui.log"
node qa/teaching-component/check-voice.cjs 2>&1 | tee "$report/voice-product-ui.log"
node qa/teaching-component/check-buddy.cjs 2>&1 | tee "$report/buddy-home.log"
node qa/teaching-component/check-buddy-skills-v3.cjs 2>&1 | tee "$report/buddy-skills-v3.log"
node qa/teaching-component/check-app-handoff-v3.cjs 2>&1 | tee "$report/app-handoff-v3.log"
node qa/teaching-component/check-workflow-repair.cjs 2>&1 | tee "$report/workflow-repair-v3.log"
node qa/teaching-component/check-public-search.cjs 2>&1 | tee "$report/public-search-ui.log"
node qa/teaching-component/check-contact-handoff.cjs 2>&1 | tee "$report/contact-handoff-ui.log"
node qa/teaching-component/check-calendar-handoff.cjs 2>&1 | tee "$report/calendar-handoff-ui.log"
node qa/teaching-component/check.cjs 2>&1 | tee "$report/teaching-product-ui.log"
node qa/teaching-component/check-sketch.cjs 2>&1 | tee "$report/studio-product-ui.log"
node qa/teaching-component/check-universal.cjs 2>&1 | tee "$report/universal-canvas-component.log"
node qa/teaching-component/check-scene-voice.cjs 2>&1 | tee "$report/universal-scene-voice.log"
node qa/teaching-component/check-universal-planner.cjs 2>&1 | tee "$report/universal-planner-component.log"
node qa/teaching-component/sketch-check.cjs 2>&1 | tee "$report/studio-voice-ui.log"
node qa/teaching-component/check-settings.cjs 2>&1 | tee "$report/settings-product-ui.log"

node qa/teaching-component/check-account.cjs 2>&1 | tee "$report/account-product-ui.log"
node qa/teaching-component/check-api-navigation.cjs 2>&1 | tee "$report/api-navigation-ui.log"
node qa/teaching-component/check-local-organizer.cjs 2>&1 | tee "$report/local-organizer-ui.log"
node qa/teaching-component/check-organizer-voice.cjs 2>&1 | tee "$report/organizer-voice-ui.log"

bash qa/reminder/test-alarm-dump.sh 2>&1 | tee "$report/reminder-alarm-dump.log"

bash qa/brain/test-linkage-gate.sh 2>&1 | tee "$report/brain-auditor-selftest.log"
