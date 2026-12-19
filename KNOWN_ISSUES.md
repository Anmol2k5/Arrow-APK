# Known issues and boundaries

- This is a test APK flow, not Play signing or production release. Signer
  match is not proof of in-place upgrade. Verify physical Android, OEM layout,
  clipboard, storage and offline engine behavior on a dedicated handset after
  the final package exists.
- The optional live Android inspector is read-only Bluetooth Settings only.
  Screenshot-based OCR matching works on images voluntarily imported by the
  user. No broad external window collection, external gestures, continuous
  recording, secure-screen data, system overlay or security-dialog bypass.
- The manual task planner can classify one goal into approved Settings guides.
  It does not autonomously orchestrate external applications, send messages,
  or report independent completion. The calculator runs inside Arrow.
- Offline dictation and TTS require installed compatible Hindi/English engines
  and voices. Mixed-language speech, duplex sessions, wake word and on-device
  LLM inference are unimplemented. A compatible model on the same relay
  computer is not on-device inference.
- The text provider adapters are contract-tested, not exercised with live
  credentials. Vision remains the separate reviewed-crop OpenAI route. No
  alternate vision routing, per-request model picker, usage/cost attribution
  or auto-fallback. In-app conversation snapshots are explicit and text-only;
  no background capture, automatic summarization or remote sync.
- Native/legacy panels do not all use the shell theme. No benchmark suite
  covering startup, battery, RAM or physical devices has run.
- The feature branch triggers Actions. Manual workflow dispatch requires
  default-branch registration, outside this branch-only scope.
