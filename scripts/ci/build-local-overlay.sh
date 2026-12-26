#!/usr/bin/env bash
# Package one immutable local commit using the same packaging gates as the ARM64 CI job.
# No pushes, SDK license acceptance, uploads, or signing credentials. The packaged
# APK uses the existing pinned test signer; this does not publish a Play release.
set -euo pipefail
usage(){ echo "usage: $0 --check | <full-commit-sha> <new-directory-outside-checkout>" >&2; }
check_only=0
if [[ $# == 1 && $1 == --check ]]; then check_only=1
elif [[ $# != 2 || ! $1 =~ ^[0-9a-f]{40}$ ]]; then usage; exit 2; fi

# Local lower-memory recovery: one bounded knob, not arbitrary JVM flags.
heap_mb=${ARROW_LOCAL_GRADLE_HEAP_MB:-2300}
if [[ ! "$heap_mb" =~ ^[1-9][0-9]{3}$ ]] || (( heap_mb < 1500 || heap_mb > 2300 )); then
  echo 'ARROW_LOCAL_GRADLE_HEAP_MB must be an integer 1500..2300.' >&2; exit 2
fi
root="$(cd "$(dirname "$0")/../.." && pwd -P)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
missing=()
for name in node npm python3 git tar java; do command -v "$name" >/dev/null || missing+=("$name"); done
if command -v node >/dev/null && [[ $(node -p 'process.versions.node.split(".")[0]') != 24 ]]; then missing+=("Node 24"); fi
if [[ ! -x ${JAVA_HOME:-}/bin/javac ]] || ! "$JAVA_HOME/bin/javac" -version 2>&1 | grep -Eq '^javac 17([.]|$)'; then missing+=("JAVA_HOME with JDK 17 compiler"); fi
for path in platforms/android-37/android.jar ndk/27.1.12297006/source.properties cmake/3.30.5/bin/cmake build-tools/36.0.0/aapt2 build-tools/37.0.0/aapt2 build-tools/37.0.0/apksigner build-tools/37.0.0/zipalign; do
  [[ -n "$sdk" && -s "$sdk/$path" ]] || missing+=("Android SDK: $path")
done
command -v apkanalyzer >/dev/null || missing+=("apkanalyzer in PATH")
if (( ${#missing[@]} )); then printf 'Unavailable: %s\n' "${missing[@]}" >&2; exit 3; fi
echo "Local ARM64 Overlay prerequisites found (no emulator or device verification implied); bounded Gradle heap ${heap_mb}m."
(( check_only == 0 )) || exit 0

sha="$(git -C "$root" rev-parse --verify --end-of-options "$1^{commit}")"
[[ "$sha" == "$1" ]] || { echo 'Full commit SHA required.' >&2; exit 2; }
out="$(realpath -m -- "$2")"
case "$out/" in "$root/"*) echo 'Use a new output directory outside the checkout.' >&2; exit 2;; esac
mkdir -p -- "$(dirname "$out")"
mkdir -m 700 -- "$out" || { echo 'Output must be new; not reusing previous APKs or build products.' >&2; exit 2; }
src="$out/source"; report="$out/reports"; artifact="$out/artifacts"; stage="$out/.unverified-package"
mkdir -p -- "$src" "$report" "$stage"
git -C "$root" archive --format=tar "$sha" | tar --no-same-owner -xf - -C "$src"
git -C "$root" rev-parse "$sha" "$sha^{tree}" >"$report/git-revision.txt"
printf '%s\n' "$heap_mb" >"$report/gradle-heap-mb.txt"
export ANDROID_HOME="$sdk" JAVA_HOME CI=true EXPO_NO_TELEMETRY=1 ARROW_APK_PROFILE=overlay ARROW_ENABLE_ASSISTANT_OVERLAY=1
export PATH="$JAVA_HOME/bin:$PATH"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$out/gradle-cache}"
cd "$src/mobile"
sha256sum package.json package-lock.json >"$report/npm-inputs.sha256"
npm ci --no-audit --no-fund 2>&1 | tee "$report/npm-ci.log"
./node_modules/.bin/expo prebuild --platform android --no-install 2>&1 | tee "$report/expo-prebuild.log"
sha256sum -c "$report/npm-inputs.sha256"
./node_modules/.bin/expo-modules-autolinking resolve --platform android >"$report/autolinking.txt"
for module in dev.arrow.apk.PhoneGuideModule dev.arrow.apk.OrganizerReminderModule dev.arrow.apk.LocalAssistantVoice dev.arrow.apk.clipboard.ArrowChatClipboardModule dev.arrow.localmodel.ArrowLocalModelModule dev.arrow.calccheck.ArrowCalculatorCheckModule dev.arrow.apk.drawing.ArrowDrawingBoardModule dev.arrow.apk.drawing.UniversalShelfModule dev.arrow.apk.drawing.ArrowUniversalAssetModule dev.arrow.apk.drawing.UniversalPipModule; do
  grep -Fq "$module" "$report/autolinking.txt" || { echo "Missing required module: $module" >&2; exit 1; }
done
python3 ../scripts/ci/pin-gradle-wrapper.py android/gradle/wrapper/gradle-wrapper.properties
printf '\n' >> android/app/proguard-rules.pro
cat ../scripts/ci/apk-verification.pro >> android/app/proguard-rules.pro
python3 "$src/scripts/ci/local_release_receipt.py" stamp "$root" "$sha" "$src" | tee "$report/source-archive.json"
cd android
offline=()
[[ "${ARROW_GRADLE_OFFLINE:-0}" != 1 ]] || offline+=(--offline)
bash "$src/scripts/ci/run-gradle-release.sh" "$report/gradle-release.log" ./gradlew \
  --init-script "$src/scripts/ci/foojay-portal.init.gradle" --init-script "$src/scripts/ci/local-metro-workers.init.gradle" \
  "${offline[@]}" --no-daemon --console=plain --max-workers=1 \
  -Dorg.gradle.parallel=false "-Dorg.gradle.jvmargs=-Xmx${heap_mb}m" -Pkotlin.compiler.execution.strategy=in-process \
  -PreactNativeArchitectures=arm64-v8a -ParrowEnableLocalOcr=true -ParrowBundleDevanagari=true \
  -ParrowEnableSettingsInspector=true :app:assembleRelease
grep -Fq ':app:createBundleReleaseJsAndAssets' "$report/gradle-release.log"
cd "$src"
release_classes="$src/mobile/modules/arrow-phone-guide/android/build/intermediates/aar_main_jar/release/syncReleaseLibJars/classes.jar"
test -s "$release_classes"
bash qa/brain/audit-release.sh "$release_classes" | tee "$report/brain-release-linkage.log"
bash scripts/ci/package-arrow-apk.sh "$stage" "$report"
python3 scripts/ci/local_release_receipt.py verify "$sha" "$(git -C "$root" rev-parse "$sha^{tree}")" \
  "$stage/Arrow-AI-Complete-ARM64-Overlay.apk" \
  "$src/mobile/android/app/build/generated/assets/react/release/index.android.bundle" | tee "$report/apk-source-receipt.json"
cp "$report/apk-source-receipt.json" "$stage/"
mv -- "$stage" "$artifact"
printf 'Verified package: %s\n' "$artifact/Arrow-AI-Complete-ARM64-Overlay.apk"
