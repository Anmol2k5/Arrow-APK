#!/usr/bin/env bash
# Build only the separate synthetic calculator. Never use production credentials.
set -euo pipefail
here=$(cd -- "$(dirname -- "$0")/.." && pwd)
src="$here/test-fixtures/calculator"
out=$(realpath -m "${1:?Output calculator APK path}")
key=${ARROW_FIXTURE_KEYSTORE:-$here/mobile/android/app/debug.keystore}
: "${ANDROID_HOME:?Android SDK is required}"
tools="$ANDROID_HOME/build-tools/37.0.0"
platform="$ANDROID_HOME/platforms/android-37/android.jar"
[[ -s "$platform" ]] || platform="$ANDROID_HOME/platforms/android-37.0/android.jar"
[[ -s "$platform" ]] || platform="$ANDROID_HOME/platforms/android-36/android.jar"
test -s "$platform";test -f "$key";test -x "$tools/d8"
tmp=$(mktemp -d);trap 'rm -rf -- "$tmp"' EXIT
mkdir -p "$tmp/classes" "$tmp/dex" "$tmp/test" "$(dirname -- "$out")"
jav=(java -m jdk.compiler/com.sun.tools.javac.Main)
"${jav[@]}" -d "$tmp/test" "$src"/src/dev/arrow/practice/calculator/Keypad.java \
 "$here/mobile/modules/arrow-calculator-check/android/src/main/java/dev/arrow/calccheck/CalculatorReceipt.java" "$src"/tests/CalculatorCheckTest.java
java -ea -cp "$tmp/test" CalculatorCheckTest
"${jav[@]}" -source 8 -target 8 -bootclasspath "$tools/core-lambda-stubs.jar:$platform" \
 -d "$tmp/classes" "$src"/src/dev/arrow/practice/calculator/*.java
(cd "$tmp/classes"; zip -qr "$tmp/java.jar" .)
"$tools/d8" --min-api 24 --lib "$platform" --output "$tmp/dex" "$tmp/java.jar"
"$tools/aapt2" link -I "$platform" --manifest "$src/AndroidManifest.xml" -o "$tmp/raw.apk"
(cd "$tmp/dex";zip -q "$tmp/raw.apk" classes.dex)
"$tools/zipalign" -f 4 "$tmp/raw.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android \
 --v4-signing-enabled false --out "$out" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$out"
"$tools/zipalign" -c 4 "$out"
if "$tools/aapt" dump permissions "$out" | grep -q '^uses-permission'; then echo "Unexpected fixture permission";exit 1;fi
sha256sum "$out"
