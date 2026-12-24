#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")/../.." && pwd)"; t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
native="$here/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk"
if command -v javac >/dev/null; then jc=(javac); else jc=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${jc[@]}" -source 17 -target 17 -d "$t" "$native"/{WakeHandoff,WakeAcoustic,WakeDockMath,WakeSpeechTurn,BuddyWindowProof}.java "$here/qa/wake"/{WakeInvariants,WakeActivationV14Test}.java
java -cp "$t" dev.arrow.apk.WakeInvariants
java -cp "$t" dev.arrow.apk.WakeActivationV14Test
"${jc[@]}" -source 17 -target 17 -d "$t" "$native"/{BuddyAccess,VoiceLaunchPolicy,WakeCommand,WakeConversation,BuddyRoute,BuddyPause}.java "$here/qa/wake/"{BuddyRouteTest,BuddyPauseTest}.java
java -ea -cp "$t" dev.arrow.apk.BuddyRouteTest
"${jc[@]}" -source 17 -target 17 -d "$t" -cp "$t" "$native/BuddySession.java" "$here/qa/wake/BuddySessionTest.java"
java -ea -cp "$t" dev.arrow.apk.BuddySessionTest
java -ea -cp "$t" dev.arrow.apk.BuddyPauseTest
