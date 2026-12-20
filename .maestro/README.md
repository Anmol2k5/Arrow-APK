# Disposable Android emulator flows

Run these only on a fresh, explicitly authorized synthetic test **AVD**. Some scenarios clear
Arrow app data; all set runtime permissions to denied at launch so Maestro cannot auto-grant
microphone or camera. Do not point the suite at a personal phone, production data or a live account.
Normal app use does not require ADB, Maestro, an emulator or any of the test companions.

Use the matching commit’s [emulator workflow](../.github/workflows/verify-arrow-emulator.yml)
and [verification guide](../docs/emulator-verification.md). It builds the standalone x86_64 app and
separate test companions, installs them on its own virtual device, runs Android instrumentation and
the local flows, and uploads a JUnit report per attempted Maestro flow. The independent system
calculator flow is run only when a supported unambiguous system calculator is actually present; an
unavailable result is recorded separately, never counted as a pass.

Local YAML parsing and JVM or Node policy tests do not prove UI results. Use the matching workflow
reports for runtime evidence; physical-device and credentialed-provider tests remain distinct.
