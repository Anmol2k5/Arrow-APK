#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf -- "$out"' EXIT
n=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk
"${ARROW_KOTLINC:-kotlinc}" -jvm-target 17 -include-runtime -d "$out/bench.jar" \
  "$n"/{AgentPlan,AgentScreenPolicy,AgentGuideLabels,DeviceEngineTypes,DeviceScreenProjection}.kt qa/perception/ProjectionBenchmark.kt
java -Xms64m -Xmx256m -jar "$out/bench.jar"
