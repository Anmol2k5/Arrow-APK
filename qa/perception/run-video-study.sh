#!/usr/bin/env bash
# Pure host policy + compilation of the actual native Activity and decoder against Android.
# Optional instrumentation/real decoder verification is a different check; never implied here.
set -euo pipefail
cd "$(dirname "$0")/../.."
out="$(mktemp -d)";trap 'rm -rf -- "$out"' EXIT
native=mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow
phone=phone-guide/src/dev/arrow/phone
javac -d "$out" "$phone/ScreenTextTargets.java" "$native/phone/VideoFrameRules.java" phone-guide/tests/VideoFrameRulesTest.java
java -ea -cp "$out" dev.arrow.phone.VideoFrameRulesTest
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
jar="${ARROW_ANDROID_JAR:-$sdk/platforms/android-37.0/android.jar}"
if [[ ! -f "$jar" ]];then printf 'No Android SDK jar at %s; native compilation NOT run.\n' "$jar";exit 0;fi
javac -cp "$out:$jar" -d "$out" "$phone/LocalOcrEngine.java" phone-guide/standalone-src/dev/arrow/phone/LocalOcrFactory.java \
 "$native/apk/ArrowIslandSessions.java" "$native/phone/LocalVideoDecoder.java" "$native/phone/VideoStudyActivity.java"
echo 'Private frame reader Activity, Android decoder and no-OCR build compiled against Android SDK.'
