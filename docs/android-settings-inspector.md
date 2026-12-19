# Arrow Android: read-only Bluetooth Settings inspector

## Audit of the Device Engine Lab (`9bb03fd`)

| Question | Finding |
| --- | --- |
| Are the highlight coordinates dynamic? | Yes, in the Lab. It uses actual visible Android View bounds, clipped to its viewport. |
| Is Bluetooth detection hardcoded? | The target is a registered demo control. Its bounds are dynamic, but the target selection and destination are fixed to the fixture. |
| Is the tap an Android gesture? | The approved action invokes `View.performClick()` on the current Arrow-owned control. It does not inject a touch or use Accessibility. |
| Does it use AccessibilityNodeInfo? | No. It traverses the Lab's native View hierarchy. It cannot identify arbitrary screens or other apps. |
| Is the result verified using new state? | The fixture rechecks the target before dispatch and verifies the expected owned destination after layout. This is not an independent cross-app verification. |
| Does Stop cancel actions? | Stop invalidates pending work, approval and verification. Once a click was accepted, Stop does not undo it. |

The isolated Lab remains the regression path. Its APK and JVM checks passed at the recorded checkpoint. Hardware behavior of the Lab has not been independently verified.

## Reference boundaries

[Droidrun/Mobilerun](https://github.com/droidrun/mobilerun) provides an MIT-licensed orchestration reference. [Portal at d467a96](https://github.com/droidrun/mobilerun-portal/tree/d467a96388965eeeabbea7f66c58ebf1116fe995) is AGPL-3.0-or-later; its lifecycle and visibility concepts informed the design, not its code or transport. [Poki](https://github.com/JosssphZhou/poki) is AGPL-3.0-only; the reference is its approval, visible progress and Stop experience. No upstream code or assets were incorporated.

The inspector is an opt-in personal-development build path, not a Google Play release. [Google Play's AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en) prohibits using the API to autonomously initiate, plan and execute actions or decisions. The inspector has no tap, gesture, overlay, screenshot, shell or model path. Android's service package filter is not treated as an authorization boundary.

## Surface and test sequence

To package the personal-development variant from the generated Expo Android
project, set `-ParrowEnableSettingsInspector=true` on the normal Gradle build.
Keep `-ParrowEnableLocalOcr=true` if the bundled Latin and Devanagari OCR models
are wanted, and `-PreactNativeArchitectures=arm64-v8a` for the ARM64 test APK.
The standard build leaves the inspector flag unset. Do not publish the
personal-development APK as a Play release.

1. On an authorized test device, preserve and test the original Arrow APK first. Use a synthetic Settings setup rather than real headset/account names. Confirm whether the two builds' signing certificates match before attempting an update. Do not uninstall to resolve a signer mismatch without backing up and getting the owner's approval.
2. On the personal-development variant, open **This Phone** and the Settings inspector. Read the disclosure and enable only the Arrow service through Android's own settings if you want to run the inspection. Decline or revoke it once to exercise the independent Arrow chat, voice, screenshot OCR and PC pairing paths.
3. Choose the explicit Bluetooth inspection action. The supported Android system Settings page should open, with no Bluetooth settings changed and no taps performed. Return to Arrow before the result expires. Verify the preview reports only an observed canonical Bluetooth control with valid clipped bounds or a clear unsupported/timeout result. Device names, search text, pairing codes and private form content must not appear.
4. Repeat in another orientation and with a different font size. Change to an unsupported Settings page or a different foreground app during inspection; cancel, revoke the service, or wait for expiry. Verify no stale result is displayed and no observation occurs after the request is gone. An OEM layout that cannot be recognized must fail closed.
5. Confirm the standard build has no declared inspector service and no inspector entry. On the optional build, check that the only added service requires Android's binding permission and has no screenshot or gesture capability. The APK signature, manifest, ABI, embedded JS/voice/OCR, and exact source checksum are separate checks from a device test.

Cross-app live overlays, Calculator operation, a separate random-position target application, and live provider-driven actions are not implemented in this slice and must not be reported as passing.
