#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
tools="${ARROW_BUILD_TOOLS:-$sdk/build-tools/35.0.1}"
platform="${ARROW_ANDROID_JAR:-$sdk/platforms/android-35/android.jar}"
repo="$PWD"
work="$repo/build"
apk="$work/Arrow-Phone-Guide-debug.apk"
[[ -x "$tools/aapt2" && -f "$platform" ]] || { echo 'Install SDK Platform 35 and Build Tools 35.0.1, or set ARROW_ANDROID_JAR and ARROW_BUILD_TOOLS.' >&2; exit 1; }
mkdir -p "$work"
rm -rf "$work/compiled" "$work/classes" "$work/dex" "$work/gen" "$work/test-classes"
mkdir -p "$work"/{compiled,classes,dex,gen,test-classes}
javac=(java -m jdk.compiler/com.sun.tools.javac.Main)
if command -v javac >/dev/null; then javac=(javac); fi
"$tools/aapt2" compile --dir res -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml --java "$work/gen" -o "$work/unsigned.apk" "$work/resources.zip"
mapfile -t sources < <(find src standalone-src "$work/gen" -name '*.java' -print | sort)
"${javac[@]}" -source 17 -target 17 -cp "$platform" -d "$work/classes" "${sources[@]}"
python3 - "$work/classes" "$work/input.jar" <<'PY'
import pathlib, sys, zipfile
p=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(sys.argv[2], 'w', zipfile.ZIP_DEFLATED) as z:
 for f in sorted(p.rglob('*.class')): z.write(f,f.relative_to(p))
PY
"$tools/d8" --min-api 33 --lib "$platform" --output "$work/dex" "$work/input.jar"
python3 - "$work" <<'PY'
import pathlib, sys, zipfile
p=pathlib.Path(sys.argv[1])
with zipfile.ZipFile(p/'unsigned.apk','a',zipfile.ZIP_DEFLATED) as z:
 for f in sorted((p/'dex').glob('classes*.dex')): z.write(f,f.name)
PY
"$tools/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
key="${ARROW_DEBUG_KEYSTORE:-$work/arrow-local-debug.p12}"
if [[ ! -f "$key" ]]; then
 keytool -genkeypair -noprompt -alias arrowlocal -keystore "$key" -storetype PKCS12 -storepass android -keypass android -dname 'CN=Arrow Phone Guide Local Test,O=Development' -keyalg RSA -keysize 2048 -validity 3650
fi
"$tools/apksigner" sign --ks "$key" --ks-key-alias arrowlocal --ks-pass pass:android --key-pass pass:android --out "$apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$apk"
"$tools/zipalign" -c 4 "$apk"
"$tools/aapt" dump badging "$apk" | grep -E '^(package|sdkVersion|targetSdkVersion|launchable-activity|uses-permission)'
guide=src/dev/arrow/phone
"${javac[@]}" -source 17 -target 17 -d "$work/test-classes" \
 "$guide"/{GuideCore,OcrSession,GuideProgress,SavedGuideRecipes,ScreenTextTargets,CameraReviewGate}.java \
 tests/{GuideCore,OcrSession,GuideProgress,SavedGuideRecipes,ScreenTextTargets,CameraReviewGate}Test.java
for test in GuideCore OcrSession GuideProgress SavedGuideRecipes ScreenTextTargets CameraReviewGate; do
 java -ea -cp "$work/test-classes" "dev.arrow.phone.${test}Test"
done
sha256sum "$apk"
