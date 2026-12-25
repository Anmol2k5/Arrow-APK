#!/usr/bin/env bash
# Only starts/operates our own temporary AVD, never an attached user's phone.
set -Eeuo pipefail
trap 'echo "::error::Emulator setup or check failed on line $LINENO" >&2' ERR
cd "$(dirname "$0")/../.."
: "${ANDROID_HOME:?}"
report="$(realpath -m "${1:?Report directory}")"
app="$(realpath "${2:?Arrow emulator APK}")"
fixture="$(realpath "${3:?Arrow fixture APK}")"
tests="$(realpath "${4:?Instrumentation APK}")"
calculator="$(realpath "${5:?Standalone calculator fixture APK}")"
mkdir -p "$report"
work="$(mktemp -d)"
export ANDROID_AVD_HOME="$work/avds"
mkdir -p "$ANDROID_AVD_HOME"
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
avdmanager="$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager"
sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
image='system-images;android-35;google_apis;x86_64'
# Emulator 37.3.10.0 crashed with deprecated swiftshader_indirect during the
# renderer probe. Use the documented ANGLE/SwiftShader backend by default.
# https://developer.android.com/studio/run/emulator-acceleration
# Each run uses exactly one named backend; do not auto-retry a rendering failure.
gpu_mode="${ARROW_AVD_GPU_MODE:-swangle}"
case "$gpu_mode" in swangle|swiftshader|software) ;; *) echo 'Unsupported CI graphics backend.' >&2; exit 2;; esac
printf 'requested_gpu_mode=%s\n' "$gpu_mode" > "$report/avd-graphics.txt"
# No credentials, owner data, host cameras/microphones or assistant role.
# Only the separate Camera2 test may grant permission to the synthetic front and rear lenses.
if [[ ! -c /dev/kvm || ! -r /dev/kvm || ! -w /dev/kvm ]]; then
  echo 'This job requires an accessible KVM device; no emulator test ran.' >&2; exit 2
fi
bash "$(dirname "$0")/install-sdk-packages.sh" "$sdkmanager" emulator "$image" > "$report/emulator-sdk.log"
# The launcher sets search paths for the bundled QEMU/Qt libraries. Checking
# the bare QEMU binary with ldd bypasses that setup and reports false misses.
if "$emulator" -version > "$report/emulator-version.txt" 2>&1; then
  cat "$report/emulator-version.txt"
else
  cat "$report/emulator-version.txt" >&2
  exit 2
fi
"$sdkmanager" --sdk_root="$ANDROID_HOME" --list_installed > "$report/installed-sdk.txt"
# Version-pinned official Maestro archive, not an installation script.
curl -fsSL --retry 2 --max-time 240 \
  https://github.com/mobile-dev-inc/Maestro/releases/download/cli-2.0.10/maestro.zip \
  -o "$work/maestro.zip"
echo "dbdcfbe2b673e1a6f40c65664f1ed5becad0b0a40e35d0e203dff511d05032f6  $work/maestro.zip" | sha256sum --check -
unzip -q "$work/maestro.zip" -d "$work/maestro"
maestro="$work/maestro/maestro/bin/maestro"; test -f "$maestro"; chmod u+x "$maestro"
export MAESTRO_CLI_NO_ANALYTICS=1 MAESTRO_DRIVER_STARTUP_TIMEOUT=120000
# Select a serial unused before our launch and confirm our AVD name before any mutation.
serial="emulator-5566"
if "$adb" devices | grep -q "^$serial[[:space:]]"; then echo 'Reserved emulator serial is already in use' >&2; exit 3; fi
printf 'no\n' | "$avdmanager" create avd --name arrow-ci --package "$image" --device pixel_4 --force
"$emulator" -avd arrow-ci -port 5566 -no-window -gpu "$gpu_mode" -no-snapshot -no-audio \
  -no-boot-anim -camera-front emulated -camera-back emulated -cores 2 -memory 2048 > "$report/emulator.log" 2>&1 &
emulator_pid=$!
cleanup() {
  local rc=0
  if kill -0 "$emulator_pid" 2>/dev/null; then
    kill "$emulator_pid" 2>/dev/null || true
    wait "$emulator_pid" 2>/dev/null || rc=$?
    printf 'runner_stopped_emulator_exit=%s\n' "$rc" >> "$report/avd-graphics.txt"
  else
    wait "$emulator_pid" 2>/dev/null || rc=$?
    printf 'emulator_already_exited=%s\n' "$rc" >> "$report/avd-graphics.txt"
  fi
}
trap cleanup EXIT
timeout 180 "$adb" -s "$serial" wait-for-device
[[ "$("$adb" -s "$serial" emu avd name | tr -d '\r' | head -1)" == 'arrow-ci' ]]
ad=("$adb" -s "$serial")
source scripts/ci/emulator-transport.sh
source scripts/ci/emulator-diagnostics.sh
deadline=$((SECONDS+240))
while [[ "$("${ad[@]}" shell getprop sys.boot_completed | tr -d '\r')" != 1 ]]; do
  if ((SECONDS >= deadline)) || ! kill -0 "$emulator_pid"; then echo 'Emulator failed to boot' >&2; exit 4; fi
  sleep 2
done
"${ad[@]}" shell input keyevent KEYCODE_WAKEUP
"${ad[@]}" shell wm dismiss-keyguard
for key in animator_duration_scale transition_animation_scale window_animation_scale; do
  "${ad[@]}" shell settings put global "$key" 0
done
arrow_avd_require_transport before-fresh-install || exit 4
# Guest driver facts, not any view hierarchy/window or unrestricted logcat.
{
  printf 'guest_egl=%s\n' "$(timeout 8 "${ad[@]}" shell getprop ro.hardware.egl | tr -d '\r' || true)"
  printf 'guest_vulkan=%s\n' "$(timeout 8 "${ad[@]}" shell getprop ro.hardware.vulkan | tr -d '\r' || true)"
  timeout 8 "${ad[@]}" shell dumpsys SurfaceFlinger | tr -d '\r' | awk '/^[[:space:]]*GLES: / {print substr($0,1,400); exit}' || true
} >> "$report/avd-graphics.txt"
# A fresh AVD has no existing app data. Do not use -g for the application under test.
"${ad[@]}" install "$app"
"${ad[@]}" install "$fixture"
"${ad[@]}" install "$calculator"
"${ad[@]}" install "$(dirname "$app")/Arrow-Library-QA.apk"
"${ad[@]}" install -t "$tests"
"${ad[@]}" shell getprop ro.build.fingerprint | tr -d '\r' > "$report/avd-build.txt"
# Capture time-to-launch; this is one disposable emulator sample, not a hardware benchmark.
activity="$("${ad[@]}" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER com.arrowcompanion.apk | tr -d '\r' | tail -1)"
[[ "$activity" == com.arrowcompanion.apk/* ]]
"${ad[@]}" shell am start -W -S -n "$activity" > "$report/emulator-cold-launch.txt"
grep -q 'Status: ok' "$report/emulator-cold-launch.txt"
failed=0
profile="${ARROW_APK_PROFILE:-base}"
# Independent GPU probe gets its own outcome even if a later, unrelated fixture fails.
# The only exported bitmap is the controlled 128x128 TextureView (not a screenshot).
arrow_avd_require_transport before-renderer || exit 4
if ! timeout 240 "${ad[@]}" shell am instrument -w -e profile "$profile" -e universalOnly true dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner > "$work/renderer-result.txt" ||
   ! grep -q 'arrow_result=PASS: actual Filament pixels' "$work/renderer-result.txt" ||
   ! grep -q 'INSTRUMENTATION_CODE: -1' "$work/renderer-result.txt"; then
  summary="$(arrow_avd_u3d_failure_summary "$work/renderer-result.txt" render)"
  echo "::error::Universal 3D instrumentation failed: $summary" >&2; failed=1
  # Preserve bounded *synthetic* app-owned frames on failure for diagnosis, in a
  # distinct directory. The gate above stays failed; no pass manifest is created.
  python3 scripts/ci/save-render-evidence.py --failed-diagnostics "$work/renderer-result.txt" "$report" "$profile" ||
    echo 'Partial synthetic diagnostic frames unavailable or invalid.' >&2
else
  if ! python3 scripts/ci/save-render-evidence.py "$work/renderer-result.txt" "$report" "$profile" "$gpu_mode"; then
    echo '::error::Synthetic render evidence missing or invalid' >&2; failed=1
  fi
fi
sed -E '/arrow_[[:alpha:]]+_png=/d' "$work/renderer-result.txt" | tee "$report/universal-renderer.txt"
arrow_avd_require_transport after-renderer || exit 4
if [[ "$profile" == overlay ]]; then
  source scripts/ci/check-avd-3d-files.sh
  if ! arrow_avd_check_files; then
    summary="$(arrow_avd_files_failure_summary "$report")"
    echo "::error::Fresh AVD project storage, Files export or candidate reinstall check failed: $summary (see files-* reports)." >&2
    failed=1
  fi
  arrow_avd_require_transport after-files || exit 4
fi
if ! timeout 150 "${ad[@]}" shell am instrument -w -e profile "$profile" dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner > "$report/instrumentation.txt" ||
   ! grep -q 'arrow_result=PASS:' "$report/instrumentation.txt" ||
   ! grep -q 'INSTRUMENTATION_CODE: -1' "$report/instrumentation.txt"; then
  # Dashboard annotations use only controlled fixture codes, never screen text or stack traces.
  # Preserve the underlying report for authorized diagnostics.
  stage="$(sed -nE 's/^INSTRUMENTATION_RESULT: arrow_stage=(START|FRONT_CAMERA|REVIEWED_LAUNCHER|VOICE_HOME|OFFLINE_SKILLS|CANVAS_3D_(OPEN|PARTS|ACCOUNT|MODEL|CAMERA|MOTION|RETURN)|EXPORTS|REVIEWED_MEDIA|LESSON_PLAYBACK|ICON_GUIDE|REVIEWED_CATALOG)\r?$/\1/p' "$report/instrumentation.txt" | head -1)"
  code="$(sed -nE 's/^INSTRUMENTATION_RESULT: arrow_error=[A-Za-z]+: ((DEVICE_LAUNCHER|CATALOG_BRAIN)_[A-Za-z0-9_]{1,64})\r?$/\1/p' "$report/instrumentation.txt" | head -1)"
  echo "::error::Android instrumentation failed at ${stage:-UNKNOWN} (${code:-see instrumentation report})" >&2; failed=1
fi
cat "$report/instrumentation.txt"
# Run real Camera2 against the AVD's synthetic lenses, separately from the
# no-permission suite. Use the normal Android permission dialog, never pm grant.
arrow_avd_require_transport before-camera-fixture || exit 4
camera_profile_failed=0
if ! timeout 120 "${ad[@]}" shell am instrument -w -e frontCameraOnly true dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner > "$report/front-camera.txt" ||
   ! grep -q 'arrow_result=PASS: real emulated front camera' "$report/front-camera.txt" ||
   ! grep -q 'INSTRUMENTATION_CODE: -1' "$report/front-camera.txt"; then
  echo '::error::Emulated lens switching, capture or review verification failed.' >&2
  camera_profile_failed=1
fi
cat "$report/front-camera.txt"
arrow_avd_require_transport after-camera-fixture || exit 4
# Clearing/revoking is scoped to the serial verified above and occurs after
# instrumentation because permission revocation terminates its target process.
if ! "${ad[@]}" shell pm revoke com.arrowcompanion.apk android.permission.CAMERA; then
  echo '::error::Could not revoke synthetic camera scenario permissions.' >&2
  camera_profile_failed=1
fi
if ! "${ad[@]}" shell pm clear com.arrowcompanion.apk >/dev/null; then
  echo '::error::Could not clear synthetic camera scenario state.' >&2
  camera_profile_failed=1
fi
if ((camera_profile_failed)); then failed=1; fi
# A separate clean organizer fixture. Only exercise disposable AVD data, and
# never run after an unsuccessful app reset. No synthetic notification fires.
arrow_avd_require_transport before-reminder-fixture || exit 4
if ! "${ad[@]}" shell pm clear com.arrowcompanion.apk >/dev/null; then
  echo '::error::Could not isolate synthetic reminder fixture.' >&2
  exit 4
fi
if ! timeout 300 "${ad[@]}" shell am instrument -w -e reminderOnly true dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner > "$report/reminder-alarm.txt" ||
   ! grep -Fq 'arrow_result=PASS: reviewed UI and OS alarm schedule, replacement and cancellation; no delivery claimed' "$report/reminder-alarm.txt" ||
   ! grep -Fq 'INSTRUMENTATION_CODE: -1' "$report/reminder-alarm.txt"; then
  echo '::error::Local reminder UI or independent Android AlarmManager evidence failed.' >&2
  failed=1
fi
cat "$report/reminder-alarm.txt"
arrow_avd_require_transport after-reminder-fixture || exit 4
"${ad[@]}" shell pm clear com.arrowcompanion.apk >/dev/null || exit 4
export ANDROID_SERIAL="$serial"
# Run every committed flow, not just smoke tests added in this lane.
shopt -s nullglob
case "$profile" in
  base) flows=(.maestro/*.yaml); (( ${#flows[@]} >= 3 )) ;;
  overlay) flows=(.maestro/overlay/*.yaml); (( ${#flows[@]} >= 1 )) ;;
  *) echo "Unknown emulator profile." >&2; exit 4 ;;
esac
run_flow() {
  local name="$1" flow="$2"
  timeout 300 "$maestro" --device "$serial" test --format junit \
    --output "$report/${name}.xml" --test-output-dir "$work/maestro-out/${name}" "$flow"
}
for flow in "${flows[@]}"; do
  # The real-system flow requires a verified system calculator; it is run separately below.
  [[ "$(basename "$flow")" != 'arrow-system-calculator.yaml' ]] || continue
  name="$(basename "$flow" .yaml)"
  # Synthetic test-only app state; do not run this against physical devices.
  arrow_avd_require_transport "before-$name" || exit 4
  if ! "${ad[@]}" shell pm clear com.arrowcompanion.apk >/dev/null; then
    echo "::error::Emulator not ready for $name" >&2; failed=1; continue
  fi
  if run_flow "$name" "$flow" 2>&1 | tee "$report/${name}.log"; then continue; else rc=$?; fi
  # Retry only a logged transport failure, never an assertion or app crash.
  if grep -Fqi 'device offline' "$report/${name}.log" && arrow_avd_require_transport "after-offline-$name" &&
    "${ad[@]}" shell pm clear com.arrowcompanion.apk >/dev/null; then
    mv "$report/${name}.log" "$report/${name}-offline-attempt.log"
    if [[ -f "$report/${name}.xml" ]]; then
      mv "$report/${name}.xml" "$report/${name}-offline-attempt.xml"
    fi
    if run_flow "$name" "$flow" 2>&1 | tee "$report/${name}.log"; then continue; else rc=$?; fi
  fi
  # The synthetic flow runs offline with no user account. Retain only the
  # failing Maestro command, never view hierarchies or screenshots.
  # Maestro JUnit summaries use "Failed" (not always uppercase). The
  # detail can follow the title and duration on an indented second line.
  summary="$(LC_ALL=C tr '\r' '\n' < "$report/${name}.log" |
    awk 'tolower($0) ~ /failed|failure|unable to|exception|assertion is false|not found|timed out|error:/ {show=1}
         show && n++ < 3 {print substr($0,1,400)}' |
    LC_ALL=C tr -cd '[:alnum:] .,()_/-' | cut -c1-440)"
  echo "::error file=$flow::Maestro failed in $name (exit $rc) ${summary:-No failure text in console}" >&2; failed=1
done
# Standard x86 retains the full suite; overlay x86 runs the common
# instrumentation above and the targeted Android consent flow only.
arrow_avd_require_transport after-maestro || exit 4
if [[ "$profile" == overlay ]]; then exit "$failed"; fi
# Distinct from the synthetic calculator. Never install a replacement or attribute
# Maestro's keypad taps to Arrow. An unavailable system package must remain visible.
export PATH="$(dirname "$maestro"):$ANDROID_HOME/platform-tools:$PATH"
system_status=0
timeout 420 python3 scripts/ci/check-emulator-system-calculator.py > "$report/independent-system-calculator.txt" 2>&1 || system_status=$?
cat "$report/independent-system-calculator.txt"
case "$system_status" in
  0) echo 'Independent system calculator passed (test harness operated visible keypad).' | tee -a "$report/independent-system-calculator.txt" ;;
  77) echo 'Unavailable on this image; not counted as a passing product scenario.' | tee -a "$report/independent-system-calculator.txt" ;;
  *) echo 'Independent system calculator check failed.' >&2; failed=1 ;;
esac
exit "$failed"
