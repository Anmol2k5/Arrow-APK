# Android emulator verification

The ARM64 Base/Nano workflow is deliberately separate. The emulator workflow builds a
standalone **x86_64 release** with embedded Hermes, not an ARM install candidate and not an Expo Go/Metro test.
No PC, credentials, or personal device are inputs. Base and Nano keep their different minimum SDK and AICore rules.

On a push to the approved integration branch, **Verify standalone Arrow on Android emulator**:

1. Uses locked npm dependencies, JDK 17, Android build tools 37, SDK platform 37 and the pinned Gradle distribution.
2. Builds three separate helpers: independent synthetic fixture, practice calculator and target-specific Android instrumentation.
   Test APKs are not bundled into Arrow. All test APKs use the development signer; only APKs,
   checksum manifests and source identity are uploaded, never a keystore. Targeted visibility and signing
   checks explicitly constrain cooperative test apps. This public development signer is **not** a production trust anchor.
3. Checks the app manifest, V2 signatures, profile, 16 KB alignment, x86_64 ELF headers, OCR models and embedded JS.
   The x86_64 acceptance path cannot satisfy an ARM64 build gate. Checks identities of the test apps.
4. Starts a dedicated Android 15/API 35 Google APIs x86_64 AVD with KVM on Ubuntu 24.04.
   Records the SDK/system-image and emulator revisions used. SDK system-image packages receive upstream
   revisions; this reproduces the scenario, not a byte-identical VM. Does not attach to any preexisting device.
5. Installs with no camera/microphone grants. Platform Android instrumentation opens the real launcher and
   navigates to offline skills and Settings. The runner rejects missing controls or unexpected permissions.
6. Runs version- and hash-pinned Maestro against committed synthetic flows on clean Arrow state for each
   scenario. No live model account or real communications are used. Per-flow JUnit output, instrumentation
   result and single emulator cold-launch reading are CI diagnostics, not claims about real hardware latency.
   A signed APK upload and a green emulator job are distinct acceptance criteria.

## Independent evidence and limits

Reviewed parent commit: `68d3b7d628e4fea2294f1100a189703320e65fa6` /
tree `16d92390a99df19ad318de51b6ef291f9765467d`. Clean local baseline:
TypeScript, **102 app**, **30 mock relay**, **15 Python packaging**, **5 Java** suites,
loopback TLS, **2 Kotlin** suites passed. These counts are baseline only.

The new instrumentation compiled from the Android 36 SDK against build-tools 37 on the
cloud Linux host, signed with the Expo development signer, and passed signature checks.
It was not executed there: no `/dev/kvm` or test handset. Check the exact matching GitHub
emulator run before claiming any UI flow passed. A calculator implemented as a separate
controlled test app verifies handoff but is not proof of compatibility with OEM calculators.
Offline voice recognition, camera capture, actual provider inference, OEM Accessibility
behavior, hardware battery/thermal metrics and in-place user-data upgrades require distinct
tests; the simulator cannot certify them. No live permissions were granted on any user's device.

The privacy gate also rejects obvious credential file names and concrete private-key or
provider-token patterns in the packaged APK. This is not a proof that arbitrary secrets
cannot exist. It does not print matching bytes. The live-voice emulator check opens the
consent screen without granting microphone, entering a key or contacting any provider.

The separate practice calculator verifies a package/signer-bound result; it is not an OEM calculator.
The runner also checks an independent, preinstalled Google/AOSP calculator if precisely one is present.
Maestro operates that calculator's keypad starting from Arrow's reviewed handoff. Its status is recorded
separately as passed, failed or unavailable (77). It is not evidence of autonomous production app control.
