#!/usr/bin/env bash
# Test-signed internal build only. Never publishes, installs, or creates a key.
set -euo pipefail
out="${1:?output directory}"
report="${2:?report directory}"
aab=mobile/android/app/build/outputs/bundle/release/app-release.aab
apk=mobile/android/app/build/outputs/apk/release/app-release.apk
mkdir -p "$out" "$report"
jar="$(mktemp --suffix=.jar)"; trap 'rm -f -- "$jar"' EXIT
bash scripts/ci/fetch-locked-test-tool.sh a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29 "$jar" \
  https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar
java -jar "$jar" validate --bundle="$aab" > "$report/aab-validate.log"
java -jar "$jar" dump manifest --bundle="$aab" --module=base > "$report/aab-base-manifest.xml"
known=fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c
test "$(python3 scripts/ci/apk-signer-fingerprint.py "$report/apk-signature.log")" = "$known"
java qa/release/VerifyBundleSigner.java "$aab" "$known" | tee "$report/aab-signer.log"
ver="$(node -p "require('./mobile/app.json').expo.android.versionCode")"
python3 qa/release/check_aab.py "$aab" "$apk" "$report/aab-base-manifest.xml" "$ver" | tee "$report/aab-payload.log"
install -m 0644 "$aab" "$out/Arrow-Base-ARM64-test.aab"
cp "$report/git-revision.txt" "$report/aab-signer.log" "$report/aab-payload.log" "$out/"
(cd "$out"; sha256sum Arrow-Base-ARM64-test.aab > SHA256SUMS.txt; sha256sum -c SHA256SUMS.txt)
