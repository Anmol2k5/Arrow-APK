# Arrow Android: consolidated validation

## Installation and setup

- Use the ARM64 test APK with an Android 13+ phone for the full Voice, Guide and Inspector feature set. Older Android versions may run the main app without all of those features.
- Check the exact artifact SHA-256 and signer from the delivery report. The APK uses Android test signing, not Play signing. It shares Arrow's application ID. If Android reports an incompatible existing signer, stop; do not uninstall or clear Arrow until its data is backed up and you deliberately choose to do so.
- Chat runs independently of PC pairing, Expo Go and Metro. Open **This Phone → Ask → Relay settings**, configure your own trusted HTTPS relay and choose OpenAI, Anthropic, or Gemini. The phone uses a relay token; provider keys and model IDs live only on your relay. See [relay setup](../vision-relay/README.md) for variables. There is no implicit provider fallback or external service deployed by this repo.
- Phone Guide has a separate exact-crop approval flow. Review the outlined crop, question and destination before choosing Analyze. Offline OCR uses locally bundled recognizers in the OCR build; it does not send the image or the extracted text through the chat relay. See the SDK diagnostics disclosure in [Phone Guide OCR](phone-local-ocr.md).
- Device Engine Lab uses an Arrow-owned demo only. The opt-in personal-development build separately adds a manually enabled, read-only Bluetooth Settings service. It is not an automatic permission grant or a Play release.

## One manual device pass

Use a dedicated test device and non-sensitive samples. Record OS, device, locale, artifact hash, expected result, actual result and any blocker.

1. Install the signed candidate as an update on a test installation with the matching signer (or on a clean test device); verify existing saved test prompts still exist. Do not claim migration until a real device confirms it.
2. In airplane mode, launch This Phone without PC pairing, run the offline Guide exercise, and test a synthetic crop in Latin and Devanagari. With local Hindi and English voice packs available, dictate text into the composer and read an existing response locally. Deny and then revoke microphone permission; typed chat should remain available.
3. Using your configured test relay, send harmless requests to each intended provider, confirm streamed text and Stop, and try a deliberately unconfigured provider. Check OpenAI screenshot explanation separately. A mock-provider test is not proof of provider account access.
4. In Phone Guide, choose the Bluetooth or Battery Saver recipe. Import a new screenshot after each manual action. Reuse an older image once and check that it cannot silently advance the task. Test Stop and the exact-crop review; do not use an image containing personal headset names or account details.
5. In the optional build, enable the read-only Bluetooth service from Android Accessibility settings, request one inspection, and return for the sanitized result. Review the in-Arrow pairing target diagram, then mark the walkthrough only if you located the control. Verify rotation, early return, Stop, expiration and permission revocation clear stale state. Test an unsupported layout. There should be no cross-app tap, live overlay, screenshot capture or setting changes from this inspector.
6. In Device Engine Lab, verify Guide highlights without activation; the test action runs only after explicit confirmation and only on the owned fixture. Trigger Stop and layout change before confirmation. A valid Lab result is not evidence of external app control.
7. Enable local memory/activity deliberately, save a harmless language preference, use **Voice → Use saved language**, and erase local memory or return to Privacy mode. Verify no saved record remains. This is separate from the saved prompt shelf and PC pairing records.
8. Pair against the compatible Arrow desktop build, verify text/voice/PC screen support, and test loss of connection. Open This Phone afterward and confirm local phone features remain independent.

## Capability boundaries

| Capability | Implemented path |
| --- | --- |
| Text and voice | Owner-configured streaming chat and offline OS dictation/read-aloud where supported. |
| Phone screen understanding | Manual screenshot/crop, optional local OCR, explicitly reviewed vision, optional sanitized one-shot Bluetooth Settings observation. |
| Target guidance | On-screenshot box, local Settings diagram and user-driven screenshot recipes. No live overlay on another app. |
| Action and result | Fixed official system settings handoffs; one confirmed click inside the Arrow-owned Lab. A real Calculator calculation/verification or model-directed external gesture is **not implemented**. |
| Workflow | Bounded local guide and built-in manual recipes; editable saved prompts, not a programmable autonomous workflow store. |
| Preferences and activity | Optional encrypted, bounded local data with user deletion. No stored passwords, raw screenshots, transcripts or credentials in this panel. |
| Providers | Explicitly selected OpenAI, Anthropic and Gemini relay chat; no live provider verification included in automated tests. No arbitrary endpoint adapter, paid deployment or account integration. |
| Background and floating agent | No always-on mic, floating system overlay, background screen recording, remote agent server or generalized screen actuation. |

Primary licensing references: [MIT Mobilerun orchestration](https://github.com/droidrun/mobilerun/blob/main/LICENSE), [AGPL-3.0-or-later Portal at d467a96](https://raw.githubusercontent.com/droidrun/mobilerun-portal/d467a96388965eeeabbea7f66c58ebf1116fe995/LICENSE), and [AGPL-3.0-only Poki](https://github.com/JosssphZhou/poki). They were architectural references only. Arrow source changes are original. Build dependencies include React Native/Expo and optional bundled ML Kit OCR; this note is not an exhaustive attribution audit.

### Integrated controls to include in the same pass

- Switch among Home, Chat, Skills, Activity and Settings in each available
  theme. Check the compact assistant closes cleanly, and long-press the
  Android 13+ Arrow launcher icon to open Phone Guide. Test the existing
  Quick Settings tile separately. None is an overlay over another app.
- Import a synthetic screenshot containing duplicate labels and a fictitious
  sensitive row. Draw a custom crop and try Latin/Devanagari exact label
  lookup. Confirm ambiguity is not silently selected; leave Arrow and verify
  the lookup highlight clears. Exercise Pause, Resume and Previous with
  fresh imported evidence.
- In standalone Chat, check explicitly saving, pinning, renaming, previewing,
  searching, restoring and deleting a harmless text snapshot. Loading must
  not send data. Try voice tap/hold/stop, partial display, voice preview and
  Reduce Motion on a device with installed offline packs. Check no hidden
  capture if Arrow loses focus.
- Check the manual planner with a local selection, a rejected unsupported
  provider proposal, an accepted four-setting proposal and uncertain user
  outcome. Arrow must not execute it or state it verified Android.
- Test additional OpenRouter or owner-configured compatible endpoints only if
  available. These are text adapters; local compatible inference runs on
  the relay host, not on the phone.
- In the manual Battery Saver task, request the first Android power-state
  reading while Arrow is visible, leave Arrow and change the setting yourself,
  return promptly and separately request the second read. Distinguish the
  observed value from self-reported goal completion. See
  [Battery Saver verification](android-battery-verification.md).
- Check the bilingual Display timeout recipe remains available alongside old
  saved guides; changing the setting is always manual. Check official app
  shortcut previews for a supported Calculator and YouTube install, Cancel,
  and timeout/focus loss. The status only says Android accepted a launch;
  Arrow must not claim that it observed the app or completed any task in it.
- For a local conversation, enter and search a user-written summary without
  sending it. Check v1 storage is preserved on upgrade, then review the exact
  redacted activity export and cancel the Android share sheet.
- Check the Clock Timer guide from a fresh synthetic screenshot, including
  duplicate Timer labels, a mismatched package, Cancel, and loss of focus.
  Opening Clock never starts or changes a timer. In Arrow's own countdown,
  pause/resume, background the app, try stale controls, then verify a real
  completed local countdown explicitly.
- Drag/move the compact assistant in portrait/landscape, use accessible
  docking actions, verify Reduce Motion, and stop a pending operation
  before switching to Connected PC. The launcher and card stay inside Arrow.
- Arm Voice conversation explicitly. Dictate locally and edit without
  sending; deliberately submit one harmless test prompt. Only its newly
  completed response may be read aloud; Stop and focus loss must cancel.
  Test provider errors, a partial answer and loading an archived snapshot.
- For the optional Nano profile only, verify the compatibility check and
  cancellation on an actual compatible device with an installed model. Use
  airplane mode for the inference test and confirm no fallback or download.
