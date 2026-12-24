#!/usr/bin/env bash
# One narrowly scoped retry before compilation. Do not replay an assembly
# failure, Kotlin syntax error, test failure, packaging gate, or unrelated plugin.
set -euo pipefail
log="${1:?Pass build log path}"
shift
(( $# > 0 ))
if "$@" 2>&1 | tee "$log"; then
  exit 0
else
  rc=$?
fi
# GitHub runner overlay assembly d2b1697 / job 159339217676 failed
# resolving the RN included build's exact Kotlin 2.2.0 plugin marker;
# the same locked source's Nano profile resolved it and built successfully.
# Both official Maven Central and Gradle Plugin Portal publish its marker POM.
if ! grep -Fq '@react-native/gradle-plugin/build.gradle.kts' "$log" ||
   ! grep -Fq "Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.2.0', apply: false] was not found" "$log" ||
   ! grep -Fq "could not resolve plugin artifact 'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.2.0'" "$log" ||
   grep -Eq 'Execution failed for task|^> Task .* FAILED|^e: file:' "$log"; then
  exit "$rc"
fi
cp "$log" "${log%.log}-first-attempt.log"
printf 'Retrying once: pinned RN Kotlin 2.2.0 plugin marker could not be resolved.\n'
# A new process + refresh removes negative metadata/cache entries, without
# changing any versions, dependency repositories, compiler flags or checks.
sleep 15
"$@" --refresh-dependencies 2>&1 | tee "$log"
