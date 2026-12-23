#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../../.." && pwd)"
build="$(mktemp -d)"
trap 'rm -rf -- "$build"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$build" \
 "$root/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/"{VoiceLaunchPolicy,ArrowShortcutOverlayPolicy,WakeCommand,WakeConversation}.java \
 "$root/phone-guide/tests/voice-launch/VoiceLaunchPolicyTest.java"
java -ea -cp "$build" dev.arrow.apk.VoiceLaunchPolicyTest
