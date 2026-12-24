# Universal 3D release evidence

## Start point and controls

The comparison checkout is `9a27e9f6e7a2098620b57c1d2f03d67bf09ed707` on `feature/voice-3d-scenes`. Test-only work used an independent worktree. No old APK is the Universal 3D deliverable.

* On that checkout the complete host regression command below exited 0; 340 app + 39 packaging + 30 relay = 409 named tests, with additional JVM/component checks outside that total.
* The public [historical release run](https://github.com/Anmol2k5/Arrow-APK/actions/runs/51531371374) and [historical emulator run](https://github.com/Anmol2k5/Arrow-APK/actions/runs/51531375258) succeeded at this exact revision. The historical release listing exposed an **Overlay artifact archive** of 43,661,243 bytes. This is the ZIP size, not the raw APK size. Do not subtract it from a candidate APK to estimate APK growth.
* Only `feature/arrow-universal-3d` was added to the existing workflow triggers. Main and unrelated branch refs are unchanged. A branch push runs three independent ARM64 profiles (base, Nano, overlay) and two x86_64 emulator profiles (base, overlay). None of those CI results can be inferred from the host suite.

## Reproduce

Use Node 24 and JDK 17+, run `npm ci` inside `mobile`. Run from the repository root:

```bash
bash scripts/ci/run-arrow-tests.sh /tmp/arrow-tests
ARROW_DEVICE_ANDROID_JAR="$ANDROID_HOME/platforms/android-37/android.jar" \
  bash scripts/ci/run-device-engine-tests.sh /tmp/arrow-tests
# Optional independent desktop importer (not required on Android):
blender -b -t 1 --python-exit-code 1 -P qa/universal-3d/check_blender_import.py -- \
  /tmp/arrow-tests/universal-cpu-showcases
```

The host suite validates real generated meshes and transforms, glTF import validation, interoperable GLB, depth-buffer/visibility/picking colors, orbit/perspective, animation and crank/valve mathematics. It exercises real React UI with deliberately simulated native voice/shelf/renderer; that is **not** GPU initialization, live ASR, network AI, or a physical headset test. The suite saves a real fallback raster PNG and generated GLB for each of the eight flagship scenes and eight scientific visualization scenes and a clearly labeled contact sheet; images stay in test reports, not the APK.

An independent host run imported all 16 exports in Blender 4.3.2, each with geometry and assigned materials. Examples: 70 mesh objects in the airliner, 53 in the turbofan, 62 in the AC transformer, and 90 in the mathematical saddle surface. The Apache-2.0 Khronos validator (hash-locked test-only npm package) reported zero errors and warnings for those 16 GLBs and the separate synthetic interop sample. These are exported assets, not assertions of photorealism or Android FPS.

## Hardware-renderer acceptance (dedicated disposable emulator)

1. The emulator-only gate initializes the **production** UniversalSurface against Filament JNI, requests a two-object scene, then samples only its 128×128 child texture. It verifies red **and** green pixels, a moving silhouette, recolored material and recreation after explicit disposal. Software fallback or a blank frame cannot satisfy this check.
2. The Overlay gate stages the production parser's real output for the synthetic transcript `Ek 3D aeroplane banao` and enters the normal Buddy deep link. It requires the real scene title, native hardware-ready status and a nonblank, multicolored frame from that scene; it closes the product UI and checks that microphone permission was not granted. This is a transcript handoff test, not an actual microphone recording or live AI request.
3. The report includes `universal-renderer.txt`, `universal-fixture-render.png`, `universal-first-pixels.txt`, and on overlay, `universal-passenger-aeroplane.png`. Evidence extraction rejects malformed/oversized/wrong-size PNGs. The timing covers construction to first observed colors. An additional 1.6 s sample records how many consecutive texture-presentation timestamps the poller actually saw, p50/p95 interval in milliseconds when available, and app-process PSS (KiB) before/during/after release. The poller can miss presentation events. These are not target-device FPS, native-allocation deltas, steady-state RAM, power or thermal measurements. SwiftShader on a hosted AVD is not Adreno/Mali device evidence.
4. ARM64 verification rejects both emulator driver classes, checks actual Filament/glTF JNI ELF ABI and packaged notices, Hermes bundle, profile permissions, non-exported PiP activity, module API markers, APK signature, and checksum. The x86 CI-only APK must include the drivers. Nobody should install that fixture APK as the release.

The implementation cloud has no KVM device. If no completed candidate workflow run is attached, emulator PNGs/signature/install/package size remain **unverified**, not failed tests or successful tests. The separate baseline runs above do not count for the candidate.

## Remaining physical checks

Use the resulting build, not an older release. Start with microphone denied; confirm typing still works. Then opt in and try a live Hindi and English scene edit, Stop mid-utterance, and background/return. Verify real GPU pixels, orbit/pinch and picking on Adreno and Mali; compare low-memory fallback and lifecycle cleanup through rotation, background/resume, and repeated close/reopen. Exercise each available lesson, actual speaker/voice interruption, SAF export to a user-reviewed local file, re-import including malformed input rejection, shelf persistence and Android-controlled PiP eligibility/exit. Measure frame timing and battery on the physical device rather than extrapolating from the desktop/AVD. No intermediate device testing is required to run CI.
