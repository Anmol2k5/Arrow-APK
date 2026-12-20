# Android Device Engine Lab

This local lab is available in the combined Android app under **Ask → Device Engine Lab → Open local lab**. It is separate from chat, the screenshot guide, paired PC, and real Android settings. The light panel contains two synthetic screens owned by Arrow. The lab adds no permissions, network calls, Accessibility service, screen capture, system overlays, shell tools or generic gesture APIs. Its Activity is not exported.

## Check it interactively

1. Start in **Guide (no taps)** and tap **Inspect and point**. The box should surround the visible action button without activating it. The disabled synthetic password field is outside the observation.
2. Choose **Approve one action → Review action → Confirm one tap**. Arrow rechecks the same native button and dispatches one native click. It reports success only if the expected owned destination heading is actually visible after layout. Switch back with another separate approval or by tapping the fixture button yourself.
3. Cancel the confirmation, rotate, press **Stop**, leave Arrow, and change mode. No previous approval should remain actionable. Reopening the lab begins in Guide mode. A post-dispatch stop can prevent verification, but does not undo an accepted transition. Confirmation followed by a foreground transition, stale layout, missing view, or unavailable destination must not produce a success claim.

## Implementation boundaries

The collector walks only the lab’s actual View hierarchy. It emits geometry only for registered, visible views, clips bounds to the current viewport and drops editable/sensitive nodes before reading text or building a record. Node IDs are stable only for a current layout epoch. Visible text is display-only and cannot select, dispatch, or verify an action. The action registry knows only the two installed synthetic transitions; the bridge exposes only the ability to open the Activity, not inspection or arbitrary execution. There is no serialization or transport of observations.

The core contract test is mobile/tests/DeviceFixtureEngineTest.kt. It runs on the JVM with FixtureEngine.kt and has no Android dependency:

```sh
kotlinc -jvm-target 17 mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/FixtureEngine.kt mobile/tests/DeviceFixtureEngineTest.kt -include-runtime -d /tmp/arrow-device-fixture-tests.jar
java -jar /tmp/arrow-device-fixture-tests.jar
```
 The lab needs an actual Android 13+ app launch to verify view geometry, redaction, the dialog and confidence messages.
