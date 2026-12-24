# Integrated candidate validation

See the [current assistant acceptance checklist](docs/assistant-continuation.md) for the latest evidence boundaries. Results below describe prior revisions unless explicitly labeled.

| Check | Result |
| --- | --- |
| Original archive | ZIP validated; exact recovered tree `14558c5fa8e827ed3ddff4c6f7cc6c91c01b25fa`. |
| Frozen npm install | Passed with Node 24 and the unchanged package lock. |
| TypeScript | Passed. |
| App tests | **50 passed**, including all 42 original tests, 4 chat presentation tests and 4 calculator tests. |
| Relay tests | **20 passed**, all original mocked provider contract and relay tests. No paid credentials used. |
| Native JVM Guide suites | GuideCore (100,000 randomized crops), OCR session, GuideProgress and SavedGuideRecipes passed. |
| Native JVM policies | Kotlin fixture and Bluetooth observation suites passed. |
| Java Guide → local relay | Loopback TLS/mock test passed: exact image, bearer auth, parsed region and redirects rejected. |
| Expo release preparation | Android prebuild, all three Arrow native module discoveries, app ID/versionCode and Android Hermes release export passed. |
| GitHub workflow | actionlint passed. Host JVM checks above used the available Java 21 runtime and Java/Kotlin 17 compilation targets; CI is configured to use JDK 17. |
| APK and device | No updated APK, hosted Gradle build, signature verification, physical Android test or live provider result at this checkpoint. |

CI script: `bash scripts/ci/run-arrow-tests.sh <report-directory>` after `npm ci` in `mobile`. See [build setup](RESUME.md) and [manual validation](docs/consolidated-android-validation.md).

## Expanded integration validation

- Local frozen dependency tree retained; TypeScript, **84 app tests**, **27
  mock/fixture relay tests**, and **12 APK packaging regression tests** passed. Preserves
  the original suites. New relay tests include a true local HTTP/SSE backend
  fixture, not a live commercial model.
- All five pure JVM Guide suites and both Kotlin scope/fixture suites passed,
  as did the exact-PNG HTTPS loopback transport. Official SDK 37 was used to
  compile standalone and both OCR Java variants; offline voice Kotlin compiled
  against SDK 37 with Expo DSL stubs. Standalone Guide APK (not the combined
  product) built and verified locally.
- Expo Android prebuild records the shortcut metadata and keeps package id
  and version code; Android Hermes production export passed.
- Combined build evidence, manifest/ABI/apksigner verification, artifact and
  checksum are separate claims. Run 50452372345 assembled and verified the
  signature but did not upload an APK because reporting rejected the newer
  format. Run 50453744064 verified the signer and alignment but found AAPT2 had renamed the inspector XML. The verifier now follows the final manifest resource ID, tested on an optimized APK fixture. The integrated product build must be evaluated
  by their own exact GitHub run. No physical Android, live ASR, OEM or live
  credentialed model verification performed.

Local recheck includes manual Battery Saver stale-read and verification tests,
Display guide fresh evidence and saved preference compatibility, v1 archive
migration and exact redacted export. Device behavior remains separate.

Includes three app shortcut approval tests for fixed targets and challenge
expiry/replay prevention. Physical OEM launcher acceptance remains pending.


## Freedive follow-up checkpoint

- Local TypeScript and 102 app tests passed. The original 42 app tests and
  20 original relay tests remain. 30 mock/fixture relay tests and 15 APK
  packaging tests passed; no paid API call or consumer account session was used.
- Five JVM Guide suites (including Clock selector/freshness and previous
  recipes), two Kotlin guard suites and loopback HTTPS passed.
- Both new Nano adapter source profiles compiled with Kotlin 2.2.0, Android
  SDK 37, actual Google ML Kit Prompt/Common 1.0.0 classes and Expo bridge
  stubs. This is not a merged Gradle or hardware inference test.
- The in-Arrow floating shell was typechecked and Android Hermes export
  exercised. A staged offline Maestro smoke flow remains unrun: the cloud
  machine is x86_64 with no KVM and no suitable test device attached.
- No new combined APK generated or signed at this local checkpoint.

## Expanded candidate, before hosted Android builds

- The exact previous public branch baseline `68d3b7d` was independently
  rechecked: 102 app, 30 mock relay and 15 packaging tests pass. The original
  42 app and 20 relay cases remain in the source.
- Local integration: TypeScript, 150 app tests and 22 packaging tests passed.
  The relay and loopback HTTPS suites remain part of every ARM64 run. The
  broader tests check bounded clips/text, lifecycle and privacy, strict provider
  wire formats, confirmed task steps, expiry/stale/cancel behavior and APK
  boundaries. The pinned Maestro CLI parsed all nine committed flows.
- Android Expo prebuild/autolinking and a release Hermes export passed locally
  on the integrated branch during development. Standalone Guide and fixture
  compiles and fixture signing were checked separately. These are not final
  Base/Nano installable APK or interactive evidence.
- Dot Cloud has no KVM access. Hosted emulator verification must run the actual
  x86_64 build through instrumentation and Maestro. The controlled calculator
  and separately supported system Calculator smoke are distinct evidence.
- No physical Android upgrade or install, live provider, Gemini Nano inference,
  real WebView microphone, third-party calculator automation or device
  performance benchmark is claimed. CI logs and physical outcomes are separate.

## Android phone and narrated teaching product validation

The product changes at `f0903bb76cde7b6c42a5950edc7d4189858ca041`
were integrated from `ab755105e1dbe3ff6044354b1f610ef60d92e7fb`.
No original test was removed. The final release candidate uses
`com.arrowcompanion.apk`, versionCode 4.

- Frozen lockfile installation, TypeScript, **187 app tests**, **30 relay
  tests**, and **27 APK packaging tests** passed. The previous 202 assertions
  remain, with 37 more app cases and 5 more packaging cases. These counts do
  not include JVM/Kotlin suites or separate UI traversal.
- Expo Android prebuild, six Arrow native module discoveries (including the
  Canvas renderer) and a 711-module Hermes Android release export passed.
- The real Teaching Whiteboard was traversed with simulated RN/Expo host
  controls: open the offline lesson, play/pause/seek, describe the board,
  draw and undo, answer a quiz, review a contextual request without sending,
  handle missing voice, and pause without losing local marks on blur. Run
  `npm ci --ignore-scripts && npm test` from `qa/teaching-component` with
  the app dependency tree installed.
- Phone Commands component tests used a simulated Android native bridge for
  Hindi final dictation, preview → cancel and one-shot approval, stale focus,
  and editable YouTube search. Pure-JVM tests exercise the native launch policy
  and drawing geometry, not the installed OEM Activity or canvas pixels.
- Exact APK download, verification and hosted/emulator outcomes must be
  reported from their own build runs. A physical handset, real YouTube handler,
  live provider, Gemini Nano, and audible TTS have not been tested here.

## Expanded phone workflow and drawing studio

- Resumed the tested product checkpoint on the approved Android branch;
  no baseline test files or supported features were removed.
- Application tests: 217 passed, including 30 new workflow, sketch, overlay,
  diagram, and saved lesson cases. The relay and packaging checks run
  separately in the release workflow; they are not app tests.
- Mocked React Native component traversal passed for reviewed phone actions,
  offline teaching playback, drawing tools, brush/eraser/history, local
  sketch storage, PNG/SVG bridge requests, reviewed creative generation and
  foreground speech edits. The structured AI planner also exercised a
  real local HTTPS mock relay.
- Expo config tests require opt-in permission and exact service declaration
  for the separate Overlay profile; Standard/Nano may not request overlay
  permission. Android binaries and physical OS grant/revocation results are
  evaluated separately.
- No handset camera/app dispatch, actual Android PNG/SVG picker artifacts,
  audible narrator, live service generation, AICore inference or Play
  distribution verification is claimed by these local checks.
