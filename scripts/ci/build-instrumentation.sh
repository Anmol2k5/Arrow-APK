#!/usr/bin/env bash
# Dependency-free Android instrumentation APK using only the pinned Android build tools.
# Test signer is strictly the disposable Expo template's debug keystore. Never supply a release key.
set -euo pipefail
cd "$(dirname "$0")/../.."
test -s mobile/android/app/debug.keystore
out="$(realpath -m "${1:?output apk}")"; mkdir -p "$(dirname "$out")"
tmp="$(mktemp -d)"; trap 'rm -rf -- "$tmp"' EXIT
platform="${ANDROID_HOME:?}/platforms/android-37/android.jar"
[[ -s "$platform" ]] || platform="$ANDROID_HOME/platforms/android-36/android.jar"
tools="$ANDROID_HOME/build-tools/37.0.0"
mkdir -p "$tmp/classes" "$tmp/dex"
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -source 8 -target 8 -bootclasspath "$platform" -d "$tmp/classes" qa/instrumentation/dev/arrow/ci/ArrowRunner.java
"$tools/aapt2" link -I "$platform" --manifest qa/instrumentation/AndroidManifest.xml -o "$tmp/instrumentation.apk"
"$tools/d8" --min-api 24 --lib "$platform" --output "$tmp/dex" "$tmp/classes/dev/arrow/ci/ArrowRunner.class"
(cd "$tmp/dex"; zip -Xq "$tmp/instrumentation.apk" classes.dex)
"$tools/zipalign" -f 4 "$tmp/instrumentation.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks mobile/android/app/debug.keystore --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false --out "$out" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$out"
