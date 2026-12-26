#!/usr/bin/env bash
set -euo pipefail
artifact="${1:?Pass artifact directory}"
report="${2:?Pass report directory}"
mkdir -p "$artifact" "$report"
apk=mobile/android/app/build/outputs/apk/release/app-release.apk
tools="${ANDROID_HOME:?}/build-tools/37.0.0"
profile="${ARROW_APK_PROFILE:-base}"
case "$profile" in
  base) output=Arrow-AI-Complete-ARM64.apk ;;
  nano) output=Arrow-AI-Complete-ARM64-Nano.apk ;;
  overlay) output=Arrow-AI-Complete-ARM64-Overlay.apk ;;
  *) printf 'Unsupported APK profile: %s\n' "$profile" >&2; exit 1 ;;
esac
gate=apk-input
trap 'rc=$?; printf "::error::APK package gate failed [%s] (exit %d); see reports in %s\n" "$gate" "$rc" "$report" >&2' ERR
test -s "$apk"
gate=apk-signature
"$tools/apksigner" verify --verbose --print-certs "$apk" | tee "$report/apk-signature.log"
signer="$(python3 scripts/ci/apk-signer-fingerprint.py "$report/apk-signature.log")"
# This fingerprint is public. Expo's pinned test template supplies its development signer.
expected=fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c
if [[ "$signer" == "$expected" ]]; then
  compatibility="Signer matches prior Arrow test APK; update compatibility still needs a device test."
else
  printf 'Signer differs from the prior Arrow test APK; withholding incompatible update.\n' | tee "$report/signer-compatibility.log" >&2
  false
fi
printf '%s\n' "$compatibility" | tee "$report/signer-compatibility.log"
gate=apk-alignment
"$tools/zipalign" -c -P 16 -v 4 "$apk" > "$report/apk-alignment.log"
gate=apk-manifest
apkanalyzer manifest print "$apk" > "$report/apk-manifest.xml"
apkanalyzer manifest version-code "$apk" > "$report/apk-version-code.txt"
version="$(tr -d '[:space:]' < "$report/apk-version-code.txt")"
declared="$(node -p "require('./mobile/app.json').expo.android.versionCode")"
if [[ ! "$declared" =~ ^[0-9]+$ ]] || (( declared < 14 )) || [[ "$version" != "$declared" ]]; then
  printf 'Expected APK versionCode %s (newer than baseline 13); got %s\n' "$declared" "$version" >&2
  false
fi
gate=apk-inspector-resource
inspector_path="$(python3 scripts/ci/apk-inspector-resource.py "$tools/aapt2" "$apk")"
printf '%s\n' "$inspector_path" | tee "$report/inspector-service-path.txt"
"$tools/aapt2" dump xmltree --file "$inspector_path" "$apk" > "$report/inspector-service-xml.txt"
gate=apk-content
# Only emit source locations to annotations, never raw APK data or provider errors.
exec 3>&2
python3 scripts/ci/verify-arrow-apk.py "$apk" "$report/apk-manifest.xml" "$report/inspector-service-xml.txt" "$profile" 2> >(python3 -c '
import re, sys
for line in sys.stdin:
    match = re.search(r"File .*/([a-zA-Z0-9_-]+[.]py)., line ([0-9]+)",line)
    if match:
        print("::error::APK verifier location %s line %s" % match.groups(), file=sys.stderr)
    elif line.startswith(("Unexpected APK profile:", "Unexpected ELF in ")) :
        print("::error::"+re.sub("[^a-zA-Z0-9_./ :,-]", "", line[:200]), file=sys.stderr)
    sys.stderr.write(line)
' >&3) | tee "$report/apk-content.log"
gate=apk-artifact
install -m 0644 "$apk" "$artifact/$output"
cp "$report"/{apk-signature,signer-compatibility,apk-content}.log "$artifact/"
cp "$report/git-revision.txt" "$artifact/"
(
  cd "$artifact"
  sha256sum "$output" > SHA256SUMS.txt
  sha256sum --check SHA256SUMS.txt
)
