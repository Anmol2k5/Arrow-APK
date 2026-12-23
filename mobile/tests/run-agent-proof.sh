#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
if [[ -z "${ARROW_KOTLINC:-}" ]]; then
  bash scripts/ci/fetch-locked-test-tool.sh \
    1adb6f1a5845ba0aa5a59e412e44c8e405236b957de1a9683619f1dca3b16932 "$work/kotlin.zip" \
    'https://github.com/JetBrains/kotlin/releases/download/v2.2.0/kotlin-compiler-2.2.0.zip' \
    'https://cache-redirector.jetbrains.com/github.com/JetBrains/kotlin/releases/download/v2.2.0/kotlin-compiler-2.2.0.zip'
  unzip -q "$work/kotlin.zip" -d "$work"
  ARROW_KOTLINC="$work/kotlinc/bin/kotlinc"
fi
native=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk
"$ARROW_KOTLINC" -jvm-target 17 -include-runtime -d "$work/verification.jar" \
  "$native"/{AgentPlan,AgentScreenPolicy,AgentBuddyProof,AgentBuddyScreen,AgentGuideLabels,AgentActionProof}.kt \
  mobile/tests/{AgentPlanTest,AgentScreenPolicyTest,AgentActionProofTest}.kt
for test in AgentPlanTest AgentScreenPolicyTest AgentActionProofTest; do
  java -ea -cp "$work/verification.jar" "dev.arrow.apk.${test}Kt"
done
