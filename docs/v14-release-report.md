# Arrow v14 engineering and acceptance report

Target: com.arrowcompanion.apk, Android versionCode 14, existing test signing,
ARM64 Overlay primary. Base and Nano profiles remain independent alternatives.
The release artifact must match the final pushed source tree and checksum.
This report does not claim that the physical device was tested.

## Changes and verification matrix

| Requirement | Implemented behavior | Verification boundary / status |
|---|---|---|
| P0 Start, Buddy, recognizer | Tap-first visible ready state; does not require enrolled wake word or claim microphone input while waiting. Start from a foreground activity with explicit permissions. Single callback gate, audio focus, actionable errors, Stop invalidation. | JVM and rendered component checks; fresh emulator and real handset recognizer pending. |
| Voice command and launch | Deterministic multilingual local command parser; package-bound intents for permitted apps. Optional local same-window foreground receipt rather than claiming dispatched intent was successful. | Controlled transcript + real settings handoff scenario in emulator fixture; actual device and vendor apps pending. |
| Search, compound tasks | Local English/Hindi/Hinglish YouTube, Chrome, Maps, Spotify search. Reviewed typed flow does not need an AI relay. Narrow signer-pinned YouTube query/result receipt; separate reviewed Maps/Spotify visible result check when accessible and supported. | Unit and native policy test; third-party app layouts, Chrome web search results, OEM behavior not verified. |
| Screen understanding | Fresh versioned immutable semantic snapshot, parent/row metadata, role/visibility, rotation and own-window checks. Ambiguous, stale, protected targets fail closed. | Native JVM/control fixture checks; Android catalog instrumentation pending CI; no universal screen support. |
| Vision fallback | Local OCR + icon confidence, duplicate/discordant evidence rejects, sensitive OCR veto. Guide-only pointer, no raw visual target becomes a tap. | Controlled Adwaita raster corpus 86/114 correct, zero wrong labels, 60/60 unrelated rejected. No measured phone or OEM icon accuracy. |
| Planner / recovery | reviewed semantic route re-resolution, bounded detours, explicit destination/operation proof, ordinal proposals, scope/Stop/expiry. Unexpected paths fail or ask review. | JVM and TS suite. Unrestricted autonomous third-party Accessibility operation deliberately not implemented. |
| User consent / safety | Native policy remains authoritative; protected/password/payment/OTP/system permission actions excluded. External irreversible actions remain reviewed or user performed. | Existing policy suites preserved and expanded. |
| Follow-up / workflow learning | Explicit bounded context, local semantic shortcuts only from verified outcomes, deliberate save/replay/edit/disable/delete; no previous-query leakage across apps. | Parser and pure JVM shortcut tests; real wake, audio focus, Bluetooth, OEM process lifetime pending. |
| Providers / auth | Existing configurable relay and official-eligibility experimental ChatGPT text preserved. Local commands don't depend on chat sign-in. | No live credentials or unrestricted subscription API access claimed. |
| Buddy UX | Ready/talking/processing/verification, accessible long-press menu, compact controls, dock/IME safe placement, explicit hands-free and verification setup. | Rendered RN tests and native logic; native overlay animation/device latency and reduced-motion behavior require handset. |
| Screen tutor | Bilingual local read-only 45-second control exploration in Guide; fresh highlight and invalidation if page changes. Preserve v13 per-request Buddy question path. | Native fixture + unit tests; no universal multi-app automated tutoring claim. |
| Draw and teach | Editable vectors, selection, move/resize/duplicate/stack, supported 90-degree rotation and voice edit, zoom/pan, opt-in private draft recovery, current PNG/SVG writers, offline solar and bilingual physics/calculus lessons with synchronized playback and shared Stop. | Model and rendered component checks; native export and actual voice timing/physical stylus pending. |
| Release | v14 increment, signer gate, optional AAB payload/signing gate, new controlled Android fixture tests; existing CI. | Local prebuild/test environment has no Android SDK/KVM, so CI assembly/real emulator required. |

## Acceptance scenarios

1. Tap Buddy → recognize → open YouTube: implementation and controlled
   callback/intent pipeline present; physical speech and YouTube verification
   pending. Opt in to local launch/result checks if desired.
2. YouTube Arijit Singh search: fixed package-bound intent and coarse
   local signed-YouTube result proof; actual third-party layout pending.
3. Hinglish cricket search: parser tested; physical speech pending.
4. Locate Search: semantic Guide and OCR fallback highlight only.
5. Emergency Stop: callback epoch, native and RN task cancellation covered;
   pending physical latency measurement.
6. Message draft: existing reviewed feature preserved; never auto-send.
7. Switch app during task: stale package/revision rejects reviewed actions.
8. Unfamiliar screen: bounded semantic resolver or ask/Guide; no blind taps.
9. Hands-free follow-up: explicit enrolled local detector and bounded
   conversation; synthetic 4/4 positive, 19/19 negative test utterances,
   not human/device wake accuracy.
10. Protected screen: exclusions remain; no bypass.
11. Teach page: opt-in native read-only explore-and-highlight with
    fresh observations; real app tutorials require physical testing.
12. Solar system: offline editable scene + lesson path, provider not required;
    actual TTS voice/render timing pending handset.

For settings/system and app media use official Android intents and existing
reviewed media paths; unsupported destinations fail rather than use arbitrary
URL or coordinates. No mandatory PC, ADB, root, or desktop pairing.

## Install and physical-device checklist (after verified APK is available)

Install the matching ARM64 Overlay APK, checking its package and signing
compatibility. Existing data should remain on an in-place compatible upgrade;
do not uninstall unless knowingly accepting loss of local data.

Open Arrow. Choose local usage or configure an authorized text provider.
Tap Start; grant microphone/notification permission and optional overlay through
Android system dialogs. Start Buddy. Tap the floating face and wait for
the actual speech-ready indication. Try:

- Open YouTube.
- YouTube kholo aur cricket highlights search karo.
- Chrome mein electric cars search karo.
- Search button kahan hai?
- Draw a solar system and explain it.
- Stop.

If available, opt in to local launch/result verification through Voice options
and the user-enabled accessibility service. Do not grant extra permissions to
make an unsupported task appear successful. Enable hands-free separately and
enroll the wake word only if desired. Test Stop with an in-progress command.
Test airplane mode, screen rotation, permission revocation, lock/unlock,
Bluetooth headset, keyboard/overlay docking, duplicate targets, camera preview,
saving a real PNG/SVG, Hindi and English TTS, and an upgrade on the actual
handset. Measure tap-to-ready, transcription, verified task duration and idle
battery on that phone, not the synthetic fixture.

Real authentication, speech availability, app installation/vendor behavior,
server credentials, account eligibility and device-specific limitations
cannot be established from source or fixtures alone.

## Local integration evidence

- Six specialist sets integrated on latest v13; native, screen, planning,
  voice/account, UI, and QA commits preserved in local history.
- 322 app test cases, 36 packaging test cases, 30 relay test cases passed.
  8 optional AAB verifier cases and independent synthetic signature test passed.
- TypeScript check, Overlay Expo prebuild, six native module autolinking
  checks, and a Hermes Android export (release JavaScript bundle) passed.
- Account profile and client-encrypted memory-card backup restored without
  replacing existing ChatGPT/guest authentication. The account UI fixture,
  actual Expo WebCrypto round trip, and disposable PostgreSQL fixture passed.
  No hosted backend or OAuth deployment is claimed.
- Changed Java runtime and perception code compiled with Android 14 APIs
  against real relevant peer classes and limited interface stubs; that is not
  a Gradle APK compile. Emulator instrumented scenarios are defined, not
  claimed as passing until the actual CI workflow completes.
- An optional system recognizer fallback requires separate explicit approval
  and an installed trusted speech service. Single utterance per tap; no
  continuous provider mic, no silent retry and no persisted permission.

## CI follow-up

Initial v14 commit cdd1945369a36169843d5e277d5b041981797029:
ARM64 Base, Nano and Overlay assembly, APK verification and upload passed
(run 51266616291). Overlay emulator passed; Base emulator failed instrumentation
at "Could not activate Pause lesson" (run 51266616142, job 158361164244).
All twelve Base Maestro flows and the separate emulated front-camera test
passed. Independent system calculator unavailable on the emulator was not
counted as passing. The logs do not establish whether the Pause control
was absent, offscreen, or raced with playback completion.

Follow-up makes Play, Pause, Replay and completion controls fixed, mounted
above the animated board with explicit enabled states. The Android fixture
must now observe the actual Paused status after each Pause action; the
component fixture checks enabled-state transitions and actual drawing cursor.
Updated component regression, TypeScript and all 322 app tests passed.
The new commit still requires fresh ARM64 and emulator verification.
