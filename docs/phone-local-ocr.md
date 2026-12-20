# Local text recognition in This Phone

In a combined Arrow APK built with local OCR enabled, open **This Phone → Phone Guide**, pick or share one
screenshot, tap the area you want to read, and choose **Read text offline**.
Select **Script: Latin** for English or Romanized Hindi, or switch to the bundled
**Script: हिंदी** for Devanagari. No signed-in model, relay, computer pairing,
first-use model download, or accessibility permission is required by OCR.

The recognizer gets only a bitmap containing the pixels inside the existing
selection outline, with no pointer painted into it. Results are selectable and
not saved in history or automatically copied. Selection Copy is explicit and
puts the text on the system clipboard; only do this when appropriate. OCR and
cloud **Analyze in Arrow** are separate buttons; OCR cannot trigger Analyze.
Changing the selection, clearing the screenshot, changing script, or moving
Phone Guide into the background makes any old OCR result ineligible to publish.
An already scheduled on-device task can finish internally; a new one is
blocked until it releases its slot. Recognizers and temporary crop bitmaps are
released after completion. OCR does not modify other apps.

[Google's bundled Text Recognition v2 integration](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)
uses models shipped in the APK. [Google's ML Kit privacy terms](https://developers.google.com/ml-kit/terms)
state that input data and outputs stay on-device, and the SDK may send usage
and performance metrics. Do not claim that the whole app generates zero
network traffic: the app still supports explicitly requested cloud chat and
vision in separate flows.

## Build choices

The Expo Android module pins the Google Maven bundled Latin and Devanagari
artifacts to 16.0.1. Standard combined APKs omit the SDK and OCR altogether.
For an explicit OCR-enabled combined build, pass `-ParrowEnableLocalOcr=true`
to Gradle (or set `ORG_GRADLE_PROJECT_arrowEnableLocalOcr=true` in the build
environment). This bundles both models, so the selected script works offline
from first use. For a smaller Latin-only OCR build, additionally pass
`-ParrowBundleDevanagari=false`; the unavailable script switch is omitted.
The SDK may initialize or emit metrics independently of the Read Text button
in OCR-enabled builds. Standard builds include neither that SDK nor its
automatic initializer. This feature returns text only, not highlight boxes. The [ML Kit documentation](https://developers.google.com/ml-kit/vision/text-recognition/v2/android#before-you-begin)
estimates approximately 4 MB per script per architecture; actual APK impact
should be measured against a baseline for the build being distributed.

`bash phone-guide/build.sh` still builds the dependency-free Guide-only APK.
It leaves the cloud Analyze and Share paths intact and tells users that OCR
isn't bundled in that build. The shared activity uses a build-time factory,
not reflection or a second Android activity.

## Acceptance checks

- Install the combined build on a phone that can run Phone Guide. Enable
  airplane mode before opening OCR for the first time. Create or use an image
  with separate readable labels `Battery Saver` and `बैटरी बचत`.
- Select Latin, tap the English label, and explicitly tap Read. Confirm the
  selected readable text appears and text outside the rectangle does not.
  Repeat with the Hindi script and Hindi label. Test the Latin-only package
  separately: no Hindi option, English OCR still works offline.
- Select a blank region; expect **No text found**. Swap selections, switch script,
  clear, and background the app during recognition; old OCR text must not
  resurface. Returning to the app must never start a new OCR or upload.
- Start with a known clipboard value and confirm it does not change on OCR.
  Use selection Copy explicitly only if needed. Check that cloud Analyze and
  manual Share still use their original review/consent paths.
- Verify that the packaged manifest has no new sensitive permissions. The pure
  Java `OcrSessionTest` covers the stale callback and concurrency gate but does
  not replace this phone UI/recognition test.
