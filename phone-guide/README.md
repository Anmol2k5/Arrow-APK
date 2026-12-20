# Arrow Phone Guide · Android prototype

A stand-alone **This phone** lane inspired by [Joyride v0.1.18](https://github.com/fundotinc/joyride/tree/v0.1.18), pinned at 94cde4b89a5819351f4745d2aa5f39949dd54427. This directory also builds a standalone fallback. In Arrow APK the same Guide is included alongside (but independent of) the paired PC companion. This implementation is original, based on the behavior of Joyride’s shortcut and pointing experience, not a copy of its source or assets.

## Try it on Android 13+
1. Transfer the debug-signed APK to your own phone. Install it only if you expected this test build. If Android prompts, allow installation from the file manager just for this test; switch it off afterwards. The package is separate (`dev.arrow.phoneguide`).
2. Open **Phone Guide** → **Try sample**. Tap a row, enter the four KV cache values, and check them. A targeted hint points to the first incorrect step. Get 4/4 to unlock the 8-head follow-up.
3. Take a non-sensitive screenshot. Share it to **Arrow Phone Guide**, or use **Pick screenshot**. Tap the area you want help with and type a question. The green outline bounds the crop. Review the exact outgoing pixel crop, with or without its pointer, before choosing an app.
4. **Share crop…** opens Android's chooser so you decide where it goes. If the chosen app ignores the question, **Copy question** and paste it yourself. The receiving app may keep a copy. Arrow itself has no internet permission and does not receive the answer back.
5. **Add shortcut** adds a Quick Settings tile with your permission. It only opens Arrow; it does not capture your live screen. **End / clear** clears app-held content and revokes outstanding crop links. It cannot revoke existing copies in other apps.

## Build and test
Install Android SDK Platform 35, Build Tools 35.0.1, Python 3 and a JDK 17+. Run `ANDROID_HOME=... bash build.sh`. The output is `build/Arrow-Phone-Guide-debug.apk`. The shell build uses public Android SDK CLI tools and no app dependencies. Signing is for local testing, not for Play distribution. To publish, use a release signing process and also check modern Play target/version requirements. Do not distribute the local debug keystore.

## Integration
The combined Expo Android app autolinks this code through a local module and derives the private provider authority from its application ID. The standalone build uses a separate package. Read the root README before assuming the combined APK or PC pairing runs on your device.

## Device smoke checklist
- Install exact APK on a physical Android 13+ phone; check Android 15/16 system bars and keyboard.
- Exercise launcher, screenshot picker cancel, cold share, warm share, taps in letterbox and near image edges, rotate, next image and clear.
- Try a large image, a wrong MIME and no read grant. A canceled/failed import must not display previous content.
- Share only a synthetic crop with a trusted viewer, make sure the recipient sees only the crop and stale links stop working after clear or timeout. Try keyboard access and large display text.
- Add Quick Settings tile and unlock to launch. The demo should work in airplane mode. Physical phone results are not implied by a JVM test or APK signature check.

References: [Android sharing](https://developer.android.com/training/sharing/send), [MediaProjection](https://developer.android.com/media/grow/media-projection), [TileService](https://developer.android.com/reference/android/service/quicksettings/TileService).

On-device text recognition is available only in an explicitly OCR-enabled combined Arrow APK. See the
[local OCR guide and acceptance checks](../docs/phone-local-ocr.md). The plain-Java
Guide-only APK requires no ML Kit dependencies.
