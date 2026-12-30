#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")/../.." && pwd)"; t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
native="$here/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk"
if command -v javac >/dev/null; then jc=(javac); else jc=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${jc[@]}" -source 17 -target 17 -d "$t" "$native"/{WakeHandoff,WakeAcoustic,WakeDockMath,WakeSpeechTurn,BuddyWindowProof,BuddyEndpoint}.java "$here/qa/wake"/{WakeInvariants,WakeActivationV14Test,BuddyEndpointTest}.java
java -cp "$t" dev.arrow.apk.BuddyEndpointTest
java -cp "$t" dev.arrow.apk.WakeInvariants
java -cp "$t" dev.arrow.apk.WakeActivationV14Test
"${jc[@]}" -source 17 -target 17 -d "$t" "$native"/{BuddyAccess,VoiceLaunchPolicy,WakeCommand,WakeConversation,BuddyRoute,BuddyPause,BuddyScene,BuddyPipTicket,BuddyTaskContext,BuddyCheckedTransfer}.java "$here/qa/wake/"{BuddyRouteTest,BuddyPauseTest,BuddySceneTest,BuddyPipTicketTest,BuddyTaskContextTest}.java
java -ea -cp "$t" dev.arrow.apk.BuddyRouteTest
java -ea -cp "$t" dev.arrow.apk.BuddyPauseTest
java -ea -cp "$t" dev.arrow.apk.BuddySceneTest
java -ea -cp "$t" dev.arrow.apk.BuddyPipTicketTest
java -ea -cp "$t" dev.arrow.apk.BuddyTaskContextTest
"${jc[@]}" -source 17 -target 17 -d "$t" -cp "$t" "$native/BuddySession.java" "$here/qa/wake/BuddySessionTest.java" "$here/qa/wake/BuddyCancellationReentrancy.java"
java -ea -cp "$t" dev.arrow.apk.BuddySessionTest
java -ea -cp "$t" dev.arrow.apk.BuddyCancellationReentrancy
"${jc[@]}" -source 17 -target 17 -d "$t" "$here/mobile/modules/arrow-drawing-board/android/src/main/java/dev/arrow/apk/drawing/UniversalCardGeometry.java" "$here/qa/wake/UniversalCardGeometryTest.java"
java -ea -cp "$t" dev.arrow.apk.drawing.UniversalCardGeometryTest
"${jc[@]}" -source 17 -target 17 -d "$t" "$native/BuddySceneCue.java" "$here/qa/wake/BuddySceneCueTest.java"
java -ea -cp "$t" dev.arrow.apk.BuddySceneCueTest

"${jc[@]}" -source 17 -target 17 -d "$t" "$native/VoiceFocusFence.java" "$here/qa/wake/VoiceFocusFenceTest.java"
java -ea -cp "$t" dev.arrow.apk.VoiceFocusFenceTest

"${jc[@]}" -source 17 -target 17 -d "$t" "$native/BuddyOrganizerDraft.java" "$here/qa/wake/BuddyOrganizerDraftTest.java"
java -ea -cp "$t" dev.arrow.apk.BuddyOrganizerDraftTest

"${jc[@]}" -source 17 -target 17 -cp "$t" -d "$t" "$native/BuddySkillRouter.java" "$here/qa/wake/BuddySkillRouterV3Test.java"
java -ea -cp "$t" dev.arrow.apk.BuddySkillRouterV3Test

"${jc[@]}" -source 17 -target 17 -cp "$t" -d "$t" "$native/BuddyNavStop.java" "$here/qa/wake/BuddyNavigationStopTest.java"
java -ea -cp "$t" dev.arrow.apk.BuddyNavigationStopTest
"${jc[@]}" -source 17 -target 17 -cp "$t" -d "$t" "$native/ReviewedVoiceGoal.java" "$here/qa/wake/ReviewedVoiceGoalTest.java"
java -ea -cp "$t" dev.arrow.apk.ReviewedVoiceGoalTest
"${jc[@]}" -source 17 -target 17 -d "$t" "$native/BuddyTurnLog.java" "$here/qa/wake/BuddyTurnLogTest.java"
java -ea -cp "$t" dev.arrow.apk.BuddyTurnLogTest
"${jc[@]}" -source 17 -target 17 -cp "$t" -d "$t" "$here/qa/wake/BuddyRuntimeConversationTest.java"
java -ea -cp "$t" dev.arrow.apk.BuddyRuntimeConversationTest

"${jc[@]}" -source 17 -target 17 -d "$t" "$native/LearnedRouteEnvelope.java" "$here/qa/wake/LearnedRouteEnvelopeTest.java"
java -ea -cp "$t" dev.arrow.apk.LearnedRouteEnvelopeTest
