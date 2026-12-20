# Known issues and boundaries

The [current assistant acceptance checklist](docs/assistant-continuation.md) takes precedence over historical feature descriptions below. Wake-word accuracy, live AI, Android OEM controls and physical installation are not inferred from automated tests.

- This is a test APK flow, not Play signing or production release. Signer
  match is not proof of in-place upgrade. Verify physical Android, OEM layout,
  clipboard, storage and offline engine behavior on a dedicated handset after
  the final package exists.
- The optional live Android inspector is read-only Bluetooth Settings only.
  Screenshot-based OCR matching works on images voluntarily imported by the
  user. No broad external window collection, external gestures, continuous
  recording, secure-screen data or security-dialog bypass. Only the optional overlay build can show a temporary floating shortcut.
- The manual task planner can classify one goal into approved Settings guides.
  It does not autonomously orchestrate external applications, send messages,
  or report independent completion. The calculator runs inside Arrow.
- Offline dictation and TTS require installed compatible Hindi/English engines
  and voices. Mixed-language speech, duplex sessions, wake word and provider-native duplex audio are unimplemented. An optional
  SDK adapter can use installed Gemini Nano on compatible devices; it is not
  in the base build and live inference has not been exercised. A compatible
  relay-hosted inference service is not on-device inference.
- The text provider adapters are contract-tested, not exercised with live
  credentials. Vision remains the separate reviewed-crop OpenAI route. No
  alternate vision routing, per-request model picker, usage/cost attribution
  or auto-fallback. In-app conversation snapshots are explicit and text-only;
  no background capture, automatic summarization or remote sync.
- Native/legacy panels do not all use the shell theme. No benchmark suite
  covering startup, battery, RAM or physical devices has run.
- The feature branch triggers Actions. Manual workflow dispatch requires
  default-branch registration, outside this branch-only scope.

- The Clock helper shares no live accessibility tree. It can open a supported
  system Timer screen after exact preview and find the Timer tab in a selected
  screenshot. It cannot start or verify a timer in that external Clock app;
  Arrow's own local countdown has separate deterministic verification.

## Current phone and teaching follow-up

- Approved commands use supported Android destination intents, not arbitrary
  app control. Resolution depends on which exportable activity an OEM or app
  version declares. No camera shutter, recording, Android permission changes,
  or automated input in a third-party application.
- The drawing canvas is local to Arrow. Lesson playback, private learner
  markings and quiz answers are session-only across app exits. Voice timing
  uses native utterance start and completion; word highlighting is only
  available when the installed offline engine emits word ranges.
- AI lesson generation needs the owner's configured relay and selected text
  provider. A malformed plan is rejected without changing the board. No live
  account, paid model response, physical rendering or audible speech is
  implied by mock or JVM tests.
