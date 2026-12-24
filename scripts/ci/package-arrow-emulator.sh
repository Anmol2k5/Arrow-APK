#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
out="$(realpath -m "${1:?Artifact directory}")"
report="$(realpath -m "${2:?Report directory}")"
mkdir -p "$out" "$report"
app="mobile/android/app/build/outputs/apk/release/app-release.apk"
profile="${ARROW_APK_PROFILE:-base}"
[[ "$profile" == base || "$profile" == overlay ]]
tools="${ANDROID_HOME:?}/build-tools/37.0.0"
apk="$out/Arrow-Emulator-x86_64.apk"
fixture="$out/Arrow-Cooperative-Fixture.apk"
tests="$out/Arrow-UI-Tests.apk"
calculator="$out/Arrow-Practice-Calculator.apk"
install -m 0644 "$app" "$apk"
bash fixture-android/build.sh mobile/android/app/debug.keystore "$fixture"
bash scripts/ci/build-instrumentation.sh "$tests" > "$report/instrumentation-build.txt"
ARROW_FIXTURE_KEYSTORE="$(realpath mobile/android/app/debug.keystore)" ARROW_FIXTURE_ALIAS=androiddebugkey \
  ARROW_FIXTURE_STOREPASS=android ARROW_FIXTURE_KEYPASS=android bash scripts/test-calculator-fixture.sh "$calculator"
catalog="$out/Arrow-Library-QA.apk"
bash fixture-android/build.sh mobile/android/app/debug.keystore "$catalog" catalog
signer=''
for path in "$apk" "$fixture" "$tests" "$calculator" "$catalog"; do
  name="$(basename "$path" .apk)"
  "$tools/apksigner" verify --verbose --print-certs "$path" > "$report/$name-signature.log"
  # Modern apksigner may report only the V3 certificate on newer targets. Verify the
  # Android 7 signature independently to obtain exact V2 identity, keeping the generic
  # verification above for the full supported platform range.
  "$tools/apksigner" verify --min-sdk-version 24 --max-sdk-version 24 --verbose --print-certs "$path" > "$report/$name-v2.log"
  fingerprint="$(python3 scripts/ci/apk-signer-fingerprint.py "$report/$name-v2.log")"
  if [[ -n "$signer" ]]; then [[ "$fingerprint" == "$signer" ]]; else signer="$fingerprint"; fi
  "$tools/zipalign" -c -P 16 4 "$path"
  apkanalyzer manifest print "$path" > "$report/$name-manifest.xml"
done
python3 scripts/ci/test_apk_fixture_boundaries.py "$report/Arrow-Cooperative-Fixture-manifest.xml" "$report/Arrow-UI-Tests-manifest.xml" "$report/Arrow-Practice-Calculator-manifest.xml"
path="$(python3 scripts/ci/apk-inspector-resource.py "$tools/aapt2" "$apk")"
"$tools/aapt2" dump xmltree --file "$path" "$apk" > "$report/inspector-service-xml.txt"
python3 scripts/ci/verify-arrow-apk.py "$apk" "$report/Arrow-Emulator-x86_64-manifest.xml" \
  "$report/inspector-service-xml.txt" "$profile" x86_64 | tee "$report/emulator-apk-content.txt"
cp "$report/git-revision.txt" "$out/"
(cd "$out"; sha256sum *.apk > SHA256SUMS.txt; sha256sum --check SHA256SUMS.txt)
