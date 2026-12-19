# Arrow Android assistant rollout

This tracker translates the approved Android assistant brief into verifiable slices. The first slice is a working standalone assistant, not the full product. A checked baseline means an existing check ran; it does not mean new work or Android UI passed.

## Repository audit and baseline

- [x] Preserve the Expo 58 / React Native 0.88 application, `com.arrowcompanion.apk`, and existing Android build workflow. Keep the separate Guide build and pairing protocol. Prioritize original implementation; Poki is UX reference only (AGPL-3.0-only; no code or brand adoption into MIT Arrow).
- [x] Identify reusable paths: Expo app and PC protocol in `mobile/`; shared Java Phone Guide and local Expo module; crop-consent HTTPS vision relay in `vision-relay/`; baseline instructions in `docs/phone-vision.md`.
- [x] Baseline `1be0fe2`: Node 24.24.0 TypeScript check passed, 6 protocol tests passed, 7 mock relay tests passed, Android-independent Java GuideCore assertions passed (100,000 randomized crops plus fit/hit, rotation, and staged grading). These were rerun without modifying the baseline checkout. No baseline Android launch or live-provider check was attempted.
- [x] Rerun typecheck, mobile tests and mock relay tests on integration: 17 mobile tests and 14 relay tests passed.
- [ ] Verify combined and standalone build outputs and install evidence separately.

## M1: standalone text and settings guide

- [x] Implement **Ask** without PC pairing: owner relay, incremental text, pending/error/end state, Stop, edit, regenerate, in-session search and Clear.
- [x] Implement single-provider streaming boundary via owner-controlled HTTPS relay. Provider credentials stay server-side; there is no hidden provider fallback.
- [x] Keep screenshot crop consent and add four allowlisted settings handoffs from Ask, with preview, confirmation and user-reported outcome.
- [x] Keep PC screens and protocol, voice controls, offline sample and manual crop sharing in source. Existing PC protocol tests passed; live paired-device flows are not verified.
- [x] Verify TypeScript transport → trusted local TLS → actual Python relay → mocked OpenAI Responses SSE, including rejected authentication before upstream access.
- [ ] Verify a live response and [device acceptance](docs/android-assistant-qa.md) before claiming those work on a phone.

## Later milestones and boundaries

- Integrated follow-up: preserve the Device Engine Lab, offer an optional read-only Bluetooth Settings inspection, and keep a short, foreground local walkthrough with current-observation validation and human completion. See [Settings inspection](docs/android-settings-inspector.md) and [screenshot-guided recipes](docs/android-guidance-flow.md).
- Standalone Ask can select OpenAI, Anthropic, or Gemini explicitly through an owner-configured relay. OpenAI still serves screenshot guidance. Changing the provider clears the session and never falls back automatically. The alternate providers have wire-contract mock coverage, not live service verification.
- Device-local privacy preferences and redacted activity are opt-in and explicitly deletable. They are not automatically included in chat, shared with the PC, or sent to a provider.
- The walkthrough is a bounded local guide, not a model-directed actuator. This slice does not silently capture screens, perform external gestures, overlay other apps, or execute autonomous workflows.

- M2 first code checkpoint: explicit Hindi/English Android dictation into an editable draft and read-aloud with an installed offline voice. No provider speech fallback; physical device, audio focus, and language pack behavior remain unverified. Also adds exact draft phrases that suggest a settings preview without invoking an action, and fails closed unless Android resolves a unique system handler.
- M3 first code checkpoint: optionally bundle [local OCR](docs/phone-local-ocr.md) for the selected screenshot crop, without sending it or auto-copying the text. Both bundled recognizer source variants compiled against official AAR classpaths, and the Guide-only package and OCR lifecycle tests passed. The OCR-enabled combined package and device recognition still need verification.
- M5 first code checkpoint: user-saved prompt templates are held in platform-backed local storage. Use loads an editable draft without sending or acting. Create, edit, delete and reset are explicit. This is not unattended automation or background memory.

| Slice | Deliverables that remain separate from M1 |
| --- | --- |
| M2 · Ask UX | Verify voice on device; attachments in Ask, richer formatting, opt-in persistent chat, model/capability controls and further officially supported provider adapters. |
| M3 · Screen Guide | Verify local OCR on device; region mapping; foreground, user-consented single-app MediaProjection with reliable system/Arrow Stop; manual progress checks only. Never read protected surfaces or collect background screen data. |
| M4 · User-approved tasks | Structured plans, bounded state machine, allowlisted platform intents and drafts in controlled fixtures, clear permission/confirmation/revocation boundaries, idempotency and accurate completion evidence. No cross-app autonomous accessibility workflow. |
| M5 · Assistant experience | Verify saved prompts across restart; add transparent activity, opt-in memory/history, explicit retention/deletion, notifications, accessibility and adaptive layouts. No unattended privileged actions or automatic execution after restart. |
| M6 · Compatibility and delivery | Physical Android 13+ matrix, existing desktop pairing and recovery compatibility, battery/performance, privacy review, official release signing, APK hashes, and exact evidence for all claimed functionality. |

[Play AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en) prohibits using the API to autonomously initiate, plan and execute actions or decisions. Follow the [official MediaProjection consent flow](https://developer.android.com/media/grow/media-projection) for future foreground capture. Do not equate a mock response, JVM check, successful build or APK signature with a real model call, interactive Android test, or Play readiness. Use synthetic data and designated test accounts only.

## Integrated work after codex/arrow-complete

The release path stays on the approved feature branch. No installer handoff is
made while the integrated build or verification is pending. Six independent
lanes share the latest source tree; the root stages only tested, reviewed code.

- **Screen and Guide:** exact screenshot crop and foreground local text target
  lookup; distinct fresh evidence for each manual workflow step, explicit
  Settings launch, no overlay or external taps.
- **Task planning:** fixed target/goal proposal schema; optional owner relay call
  explicitly sends only the request. The local reducer gates preview, user
  observation and outcome. It neither dispatches actions nor claims an
  unobserved result.
- **App shell:** Home, Chat, Skills, Activity and Settings; compact authorized
  in-app panel; existing Quick Settings tile, screenshot share and Android
  13+ launcher shortcut; no permission to draw over other apps.
- **Data and providers:** encrypted opt-in text snapshots and explicit restore,
  favorites and duplicate-to-editor, bounded redacted activity, fixed
  OpenRouter and owner-fixed compatible adapters with mocks and loopback.
- **Voice:** explicit foreground tap or hold, partial/level preview,
  cancellation, voice choice/rate, no cloud audio fallback.
- **Integration:** actionlint, frozen npm install, app/relay/JVM suites, full
  native release build on GitHub Actions and APK verification with test signing.

Track gaps and acceptance evidence in [FEATURE_STATUS.md](FEATURE_STATUS.md)
and [TEST_REPORT.md](TEST_REPORT.md). Retain original tests. Verify on an
approved physical test device only after the consolidated candidate exists.
