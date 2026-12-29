#!/usr/bin/env bash
# Build the optional, test-only companion (never part of the released Arrow APK).
set -euo pipefail
here=$(cd -- "$(dirname -- "$0")" && pwd)
sourceDir=src/com/arrowcompanion/fixture
if [[ "${3:-}" == catalog ]]; then
  here="$here/../qa/catalog"
  sourceDir=src/dev/arrow/catalog
fi
key=$(realpath "${1:?Path to the same Expo development debug.keystore used for the test APK}")
out=$(realpath -m "${2:?Output path for the synthetic fixture APK}")
: "${ANDROID_HOME:?Android SDK required}"
tools="$ANDROID_HOME/build-tools/37.0.0"
platform="$ANDROID_HOME/platforms/android-37/android.jar"
[[ -s $platform ]] || platform="$ANDROID_HOME/platforms/android-37.0/android.jar"
[[ -s $platform ]] || platform="$ANDROID_HOME/platforms/android-36/android.jar"
test -f "$key"; test -s "$platform"; test -x "$tools/d8"
tmp=$(mktemp -d); trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex" "$(dirname -- "$out")"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -bootclasspath "$tools/core-lambda-stubs.jar:$platform" \
    -d "$tmp/classes" "$here/$sourceDir"/*.java
(cd "$tmp/classes" && zip -qr "$tmp/classes.jar" .)
"$tools/d8" --min-api 24 --lib "$platform" --output "$tmp/dex" "$tmp/classes.jar"
resources=()
if [[ -d "$here/res" ]]; then
    "$tools/aapt2" compile --dir "$here/res" -o "$tmp/resources.zip"
    resources+=("$tmp/resources.zip")
fi
"$tools/aapt2" link -o "$tmp/unsigned.apk" -I "$platform" --manifest "$here/AndroidManifest.xml" "${resources[@]}"
(cd "$tmp/dex" && zip -q "$tmp/unsigned.apk" classes.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
# Uses the public Android development signing convention only; never accept release credentials.
"$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
    --v4-signing-enabled false --out "$out" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$out"
