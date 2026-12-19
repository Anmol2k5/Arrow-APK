# Arrow APK

Android app source based on the original Arrow Mobile companion at [9320a95](https://github.com/Anmol2k5/Arrow/tree/9320a959e91979053ebcee92701153bc55aa89a7/mobile). Phone and paired-PC modes are independent:
- **Paired PC:** existing QR pairing, text and push-to-talk, and the original PC-side confirmation gates. Requires the matching desktop Arrow build; this repo does not replace the desktop app.
- **This Phone:** text chat streams in Arrow without pairing when a trusted HTTPS relay is configured. Chat and relay access stay in app-session memory; each Send includes bounded recent chat context. The optional settings guide opens Bluetooth, Display, Battery Saver, or Wi-Fi after confirmation, without changing the setting. Chat cannot call actions.
- **Phone Guide (Android 13+):** import a screenshot, tap a region, and review the exact crop and question. With an optional, user-configured HTTPS vision relay, explicitly send the reviewed crop for an in-app answer and target highlight. Without a relay, manual sharing and the offline KV-cache lesson remain available. Provider API keys stay on the relay. Phone Guide never uses desktop pairing credentials, captures the screen in the background, or taps for you. See the [vision setup and test checklist](docs/phone-vision.md).

Start with the [relay setup](vision-relay/README.md) and [assistant acceptance tests](docs/android-assistant-qa.md). This is an implementation branch, not a production release.
See [local OCR](docs/phone-local-ocr.md) for the optional combined build that bundles Latin and Devanagari screenshot recognition. Default and Guide-only builds omit the OCR SDK.

The new Android application ID is `com.arrowcompanion.apk` so it does not overwrite the previous companion. After installing, pair it again to use PC features. The existing desktop repository and its history are not changed. The Android Guide is one local Expo module using the same Java source as the separately buildable `phone-guide/` fallback.

## Build
Run from `mobile/`: `npm ci`, `npm run typecheck`, `npm test`, and `npx expo prebuild --platform android --no-install`. Use the Android SDK/Gradle versions selected by the generated Expo project. Run release assembly with appropriate signing, or `npx expo run:android` for local development. An Expo debug build may need Metro. Don't check in the generated native project or a signing key.

A reproducible **separate Guide-only APK** is available by running `bash phone-guide/build.sh` with SDK 35 and Build Tools 35.0.1 installed; it does not contain PC companion features.

Read [desktop pairing](docs/mobile-companion.md), [source provenance](docs/PROVENANCE.md), and the [Guide device test checklist](phone-guide/README.md) before shipping.

## Integrated Android candidate

See [feature status](FEATURE_STATUS.md), [test evidence](TEST_REPORT.md),
[build and resume](RESUME.md) and [known issues](KNOWN_ISSUES.md).


See the [Freedive reference integration](docs/freedive-integration.md),
[third-party notices](THIRD_PARTY_NOTICES.md) and
[optional on-device model adapter](docs/android-gemini-nano.md).

### Phone Commands and Teaching Whiteboard

Open **This Phone → Home → Open phone commands** to use foreground dictation
or type a supported command. The Android destination is shown first and never
opened until confirmed. See the [command guide](docs/phone-voice-commands.md).

Open **This Phone → Skills → Open teaching whiteboard** to play a bundled
lesson without an internet connection or create a lesson with a reviewed
request to your configured AI relay. Drawing, mark-up, and quizzes also work
without voice. Read the [feature and device checklist](docs/android-phone-and-teach-validation.md).

## Draw and Explain together

Open **This Phone → Skills → Sketch Studio**. Draw or generate a scene, then choose **Edit sketch by voice**. Type or dictate “make the first arrow red”, “duplicate the red arrow” or “move it left”. Review each preview. “It” refers to the most recently edited mark, including a new copy. Undo returns to the previous version.

Choose **Explain my sketch** for English or Hindi teaching. Use **Include drawing in request** to add labels and simplified geometry from the board or selected mark. Inspect the exact text before sending. Without that opt-in, only your question and lesson instructions go to the configured provider. Play, pause or replay the resulting whiteboard lesson, then return to your original sketch.

For local phone use, see [phone commands](docs/phone-voice-commands.md), [workflow verification](docs/phone-workflow-planner.md) and the [optional floating menu](docs/android-reviewed-share-and-overlay.md).
