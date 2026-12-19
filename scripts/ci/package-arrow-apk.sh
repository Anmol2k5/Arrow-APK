#!/usr/bin/env bash
set -euo pipefail
artifact="${1:?Pass artifact directory}"
report="${2:?Pass report directory}"
mkdir -p "$artifact" "$report"
apk=mobile/android/app/build/outputs/apk/release/app-release.apk
tools="${ANDROID_HOME:?}/build-tools/37.0.0"
test -s "$apk"
"$tools/apksigner" verify --verbose --print-certs "$apk" | tee "$report/apk-signature.log"
grep -Fq 'Verified using v2 scheme (APK Signature Scheme v2): true' "$report/apk-signature.log"
signer="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' "$report/apk-signature.log")"
# This fingerprint is public. Expo's pinned test template supplies its development signer.
expected=fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c
if [[ "$signer" == "$expected" ]]; then
  compatibility="Signer matches prior Arrow test APK; update compatibility still needs a device test."
else
  [[ "$signer" =~ ^[[:xdigit:]]{64}$ ]]
  compatibility="Signer differs from prior Arrow test APK; only install on a clean test device."
fi
printf '%s\n' "$compatibility" | tee "$report/signer-compatibility.log"
"$tools/zipalign" -c -P 16 -v 4 "$apk" > "$report/apk-alignment.log"
apkanalyzer manifest print "$apk" > "$report/apk-manifest.xml"
apkanalyzer manifest version-code "$apk" > "$report/apk-version-code.txt"
test "$(cat "$report/apk-version-code.txt")" = 2
"$tools/aapt2" dump xmltree --file res/xml/arrow_settings_inspector_service.xml "$apk" > "$report/inspector-service-xml.txt"
python3 scripts/ci/verify-arrow-apk.py "$apk" "$report/apk-manifest.xml" "$report/inspector-service-xml.txt" | tee "$report/apk-content.log"
install -m 0644 "$apk" "$artifact/Arrow-AI-Complete-ARM64.apk"
cp "$report"/{apk-signature,signer-compatibility,apk-content}.log "$artifact/"
cp "$report/git-revision.txt" "$artifact/"
(
  cd "$artifact"
  sha256sum Arrow-AI-Complete-ARM64.apk > SHA256SUMS.txt
  sha256sum --check SHA256SUMS.txt
)
