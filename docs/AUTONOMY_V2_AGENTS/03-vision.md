# Autonomy V2 · Agent 3 · Vision and approved video context

Base: `ce354f9` (overnight tree). Specialist branch: `local/v2-vision`. All changes are local. No personal app, Internet video, screenshot stream or live model was exercised.

## Implementation and evidence matrix

| Capability | Actual behavior | Evidence and limits |
|---|---|---|
| Screen diagnosis and next-step guidance | The existing Buddy Guide now handles English, Hindi and Hinglish questions about loading, retry and missing results. It checks app-owned resource IDs, roles, visibility, safe canonical wording and hierarchy. Ambiguous state returns an abstention; the app's “offline” message is not claimed to prove network status. | New Kotlin screen-policy assertions, plus the pre-existing plan/screen/action-proof suites passed. The pointer guides; this does not authorize a tap. |
| Latest video, based on observable state | An explicitly selected Latest/Newest sort choice, competing sort option in the same pane, indexed Videos collection and positively identified first video row are required. Unsafe/ambiguous/ad/loading rows reject. No screenshot, video-title inference or guessed upload time. | Host Kotlin positive and adversarial cases, including cross-pane/foreign-group rejection. Real YouTube release/OEM accessibility layout not tested. |
| Unlabelled muted icons | A bounded local single-crop classifier handles muted foregrounds using the measured flat background, three contrast-relative masks, strong overlap and agreement. Shape similarity is not a probability that activating a control is safe. No inference path grants execution authority. | Independent rasterized artwork, different hit region, sizes, padding and light/dark colors tested; detailed counts below. Not arbitrary icon recognition. |
| Timed subtitle context | From Whiteboard → Create an AI lesson → Use a timed video excerpt: paste a bounded WebVTT/SRT excerpt, enter the observed time, and navigate the exact matching, previous or next supplied cue. Rejects overlaps and gaps. No live title/audio reconstruction. Up to 32 cues, 16K pasted characters, 320/cue. | Five focused JS tests cover caption/frame paths, plus mounted actual whiteboard control flow with mocked RN/native surfaces. Only one exact reviewed cue goes to the existing optional relay, after separate Send. None sent during the UI tests. |
| Offline video-to-drawing teaching | A selected cue that contains a complete supported linear, quadratic or cubic equation can be plotted locally with no provider. Produces the existing editable, animated geometry, intercept quiz and English/Hindi explanations. Coefficients bounded; no eval; rejects ambiguous prose or unsupported notation. | Component test verified the compiled native canvas packet contains a 121-point plotted curve and made no network requests. Pure geometry/quiz test verified multiple formulas. |
| User-selected video frames | Whiteboard → Study one frame from a local video. A private Android activity opens the installed trusted Files UI. Local MP4/WebM only, verified Files/Downloads provider and regular fd, ≤128 MiB/2h, permitted dimensions, no known DRM. A new tap decodes one nearby still with MediaMetadataRetriever; the exact frame PTS is not reported. Two local OCR options (Latin and, if bundled, Devanagari). The user can send **one visible OCR line** to an editable lesson question. All other text, pixels, media/URI and audio remain off the relay. | Activity, decoder, native policy and opt-in instrumentation driver compiled against Android SDK 37. TypeScript passed; rendered UI test covered exact handoff, no network and stale callbacks after blur. Host fixture has two independently decoded/labeled, genuinely different video frames; that is **not an Android device/ML Kit test**. |
| Session and privacy | Foreground and keyguard checks, opt-in file picker, size/timing limits, focus loss clears source/preview, lifecycle + global Stop invalidate results, no new permissions or persisted video grants, no clip recording or background observation. | File choice and code generation are not proof of a device media decode. In-flight Android decoder/model work may finish privately after a cancellation; the result cannot be displayed or handed back. Actual system Files and OEM focus behavior require a device run. |

## Icon measurements

All values are cropped-image host measurements; **no measured phone accuracy, battery cost, or third-party app detection rate**.

| Independent source | Contrast | Correct / positive | Incorrect labels on positives | Rejected / unrelated |
|---|---|---:|---:|---:|
| Adwaita system vectors | Original six 20/28/32px theme variants | 86/114 | 0 | 60/60 |
| Android SDK 37 system vectors | Original six variants | 60/72 | 0 | 30/30 |
| Adwaita | Six muted 18/24/42px offset/rectangular variants | 62/114 | 0 | 60/60 |
| Android SDK 37 | Six muted variants | 32/72 | 0 | 30/30 |

Unlabelled positives are abstentions, not successes. Examples without any muted hits on the measured fixtures: Search on both sets; camera/check/more/settings on SDK. Mask scores and corroboration are insufficient for broad deployment claims. No new third-party templates or assets were shipped; runtime-generated test-only system fixtures remain external.

## Local reproduction

- `ARROW_KOTLINC=/path/to/kotlinc/bin/kotlinc bash mobile/tests/run-agent-proof.sh`: three Kotlin plan/screen/independent proof suites passed.
- `ARROW_ICON_ANDROID_PLATFORM="$ANDROID_HOME/platforms/android-37.0" bash phone-guide/tests/icon-perception/run.sh`: original and muted corpora passed their separate rejection/accuracy gates, plus bounds, transparency, edge, texture and revision guards.
- `node --test mobile/tests/approved-video-excerpt.test.mjs`: **5 passed**.
- `(cd mobile && npm run typecheck)` and `node qa/teaching-component/check.cjs`: passed. The component test mounts the shipping whiteboard, with OS controls/transport mocked. It does not validate remote provider output, Android window management or device drawing.
- `ANDROID_HOME=… bash qa/perception/run-video-study.sh`: native policy host checks passed; actual no-OCR build Activity/Android decoder sources compiled. The integrated release build is owned by the coordinator.
- `bash qa/perception/check-video-avd.sh --fixture-only`: FFmpeg produced an original silent two-scene MP4, and independent CPU decoding/OCR found the expected text at 1 s and 3 s. This only validates the reproducible input.
- A separate real-instrumentation driver checks Android's system document picker and **actual red/blue decoded pixels, actual bundled OCR line and explicit selection**. Compile passed; **not run here** (no local test AVD). `ANDROID_SERIAL=emulator-… bash qa/perception/check-video-avd.sh --run-avd` requires the dedicated fresh English test AVD named `arrow-v2-video-fixture` with the integrated OCR-enabled candidate and matching test driver installed. Never run on a personal device.

## Remaining work and physical acceptance

1. On the OnePlus candidate, test themed/rotated/dense and custom icon layouts, actual list-sort and retry semantics, and abstention when unsupported. Compare against grounded manual labels rather than counting taps as perception accuracy.
2. Open one local clear H.264 MP4 and WebM; check portrait rotation, exact vs nearby still disclosure, decoder refusal for unsupported/profile/DRM and focus/lock/Stop revocation. Review one printed English and Hindi line; verify only that line reaches the optional explicitly reviewed lesson.
3. Cue lookup and plotting do not listen to other apps or determine an exact player position. No continuous screen/PCM buffer, unrestricted remote vision, arbitrary clip comprehension, protected-video capture or automatic app interaction was introduced. Local-video diagrams from text remain supported only for the explicit subtitle equation path; an arbitrary frame can be previewed and its reviewed printed line can feed the existing provider.
4. No user account keys, personal content or photo/video fixtures were included in the APK by this work. Local target-phone inference latency, model accuracy on real screenshots, complete-device install and OEM behavior are not verified here.
