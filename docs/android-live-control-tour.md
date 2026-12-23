# Local interactive control tour (Overlay build)

Start an authorized Guide session in a supported app, then select **Explore visible controls locally** in the native panel. Choose a control (for example, **Explain: Browse books**). The pointer locates the current control and describes its reported type, position and state. A button label is not proof of its destination. **Listen in English** or **हिंदी में सुनें** uses an installed offline voice; missing voice data leaves the visual answer available.

The tour refreshes from the selected foreground window for up to 45 seconds. Sampling slows on an unchanged screen; a newly observed layout resets the selection. Each selection independently rescans. Split windows, dialogs, changed window identity/geometry, revoked access or an unsafe observation close the tour. Pause freezes inspection; End tour leaves Guide active; global Stop closes the whole session. This is semantic screen Q&A, not continuous screenshot sharing or an open-ended remote AI call. No screen text is spoken by the tour, sent to a provider, or persisted. No new permission, model or third-party runtime.

Buddy’s one-question screen help and this longer, user-started Guide session are separate. Neither grants permission for remote visual processing.

## Provenance and limits

Original Arrow implementation. Reviewed Joyride (MIT, a4afc71: SkydiveOverlays.kt, non-touchable presentation), HeyTappy (c94c1f3: GuideOverlayController.kt, no source license found; no copying), and Skydive iOS (Apache-2.0, 1045601: SessionActivity.swift, session lifecycle). No artwork or code imported. The external Joyride handoff is unchanged. There is no Arrow/Joyride media protocol, generic MediaProjection pipeline or unrestricted external-app control. Bluetooth Settings guidance uses its separate restricted path.

Host tests cover explanation, ambiguous/unsafe/obscured targets, rect changes, clock/lease checks, adaptive sampling, and cancellation. The catalog instrumentation now exercises real accessibility observations as the fixture switches layouts; require actual CI evidence before calling this emulator-verified. OEM apps, TTS availability/quality, safe cutout placement, window touches and battery use require hardware verification.
