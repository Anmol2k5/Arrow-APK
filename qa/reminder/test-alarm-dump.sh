#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
classes="$(mktemp -d)"
trap 'rm -rf -- "$classes"' EXIT
compiler=(javac); if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$classes" qa/instrumentation/dev/arrow/ci/ReminderAlarmDump.java qa/reminder/ReminderAlarmDumpTest.java
java -cp "$classes" dev.arrow.ci.ReminderAlarmDumpTest
