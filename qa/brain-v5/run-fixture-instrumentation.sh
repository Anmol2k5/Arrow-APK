#!/usr/bin/env bash
# Opt-in: run only against an already-provisioned, disposable SDK emulator.
# Never select a physical phone, grant a permission, modify accessibility settings, or use real accounts.
set -euo pipefail
serial=${1:?pass explicit emulator-<port>}; report=${2:?new output directory}; fixture=${3:?signed seed-1337 fixture APK}
[[ "$serial" =~ ^emulator-[0-9]+$ && ! -e "$report" && -s "$fixture" ]] || exit 2
mode=${4:-liveTabsOnly}; [[ "$mode" == liveTabsOnly || "$mode" == runtimeV12Only ]] || exit 2
qemu=$(adb -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')
test "$qemu" = 1
abi=$(adb -s "$serial" shell getprop ro.product.cpu.abi | tr -d '\r')
test "$abi" = x86_64
[[ $(apkanalyzer manifest application-id "$fixture") == org.arrowqa.holdout.f539 ]]
test -z "$(apkanalyzer manifest permissions "$fixture")"
mkdir -p "$report"
tool="${ANDROID_HOME:?}/build-tools/37.0.0/apksigner"
"$tool" verify --print-certs "$fixture" >"$report/fixture-signature.txt"
grep -Fq 'certificate SHA-256 digest: fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c' "$report/fixture-signature.txt"
# Both target and instrumentation are user-installed disposable test builds; never overwrite them here.
adb -s "$serial" shell pm list instrumentation | tr -d '\r' | grep -Fq 'dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner (target=com.arrowcompanion.apk)'
sha256sum "$fixture" >"$report/fixture.sha256"
adb -s "$serial" install -r "$fixture" >"$report/install.txt"; grep -Fxq Success "$report/install.txt"
adb -s "$serial" shell am instrument -w -e profile overlay -e "${mode}" true \
  dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner | tr -d '\r' | tee "$report/instrumentation.log"
if [[ "$mode" == runtimeV12Only ]]; then
  grep -q '^INSTRUMENTATION_RESULT: arrow_result=PASS: runtime fixture node' "$report/instrumentation.log"
  grep -q '^INSTRUMENTATION_RESULT: v12_os_inputs=2$' "$report/instrumentation.log"
  grep -q '^INSTRUMENTATION_RESULT: v12_fixture_variations=3$' "$report/instrumentation.log"
else
grep -q '^INSTRUMENTATION_RESULT: arrow_result=PASS: signed fixture UI' "$report/instrumentation.log"
grep -q '^INSTRUMENTATION_RESULT: arrow_v5_os_inputs=1$' "$report/instrumentation.log"
fi
grep -q '^INSTRUMENTATION_CODE: -1$' "$report/instrumentation.log"
