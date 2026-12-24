# Arrow Android Phone Agent acceptance

For the later Overlay edition with opt-in Auto search and scroll, see [current session modes](phone-agent.md). The evidence below records the earlier reviewed-only implementation.

The expansion starts from the published `f233652ac9fe0f014265a57d31bfaf331a22c573`
(tree `e8e5fc1d65b13f7ff10d74a5546563e534bf13a2`), not `55510ba`. The earlier
checkpoint is its parent; the difference is 80 files. The exact baseline was
retested with the npm lockfile, TypeScript, 255 app, 30 relay, and 33 packaging
tests plus the existing JVM and product component checks. See the
[previous release scope](assistant-continuation.md) for its baseline.
A pass on that SHA does not certify any later commit.

## Shared runtime contract

- `PhoneAgentService` owns one selected Android application/window and one
  current observation. A target is ephemeral; the native side re-resolves
  against the latest state at approval and immediately before dispatch.
- Perception is bounded and local by default. Accessibility descriptions are
  untrusted data. Visual guidance and candidate hints never confer permission
  or become input coordinates. Screen images and raw UI text are not sent as
  planning context.
- Planner output only proposes supported steps. Guide presents the next control
  without dispatching it. Assist reviews each external action. Stop and an
  unverifiable possibly dispatched action invalidate further execution; neither
  rewinds an action that already happened.
- Product actions use official Android surfaces for launch, pick, visible
  media review, permission, and external share. Opening an external intent or
  sharesheet is not proof of playback, file delivery, or a message being sent.
- The general-purpose APK does not implement an unattended AccessibilityService
  action loop. Google Play restricts autonomous initiation, planning and
  execution under its [AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491).
  No credentials, OTP, payment authorization, permission acceptance, secure
  screen capture, hidden gesture injection, or automatic sensitive operations.

## How to read release evidence

**Production / host** means the shipped code passed isolated host checks.
**Emulator** means the reported hosted AVD job actually ran on the same release
tree. **Device pending** means a real Android phone and the actual installed
third-party package/provider are still needed. A fixture's video list, search,
or draft is not YouTube, Chrome, or WhatsApp acceptance.

The isolated offline catalog fixture covers duplicate target detection, a stale
review after a layout change, a private account dialog and safe return, delayed
loading, a supported search field and scroll. It uses the Android accessibility
tree and existing Arrow matching/dispatch functions. This test driver is in the
x86 test APK only and never in the phone APK.

## Acceptance cases and evidence required

| Case | Supported entry or limit | Physical-device witness |
|---|---|---|
| Voice → Camera | Reviewed camera launch or a request to open Arrow's media screen. Not a silent shutter. | Authorized voice turn, actual foreground viewfinder, cancel from notification/Arrow. |
| YouTube search | Reviewed exact query through verified YouTube handoff or supported search-field steps. A field match is not remote search success. | Correct foreground app, actual results for query, no unintended playback. |
| Contextual first video | Only a well-defined reviewed target or manual Guide. No promise to play an arbitrary app's first result. | Unique, current first result shown; explicit review; actual player state, where visible. |
| Chrome: Delhi weather | Reviewed steps in a supported accessible interface or manual search. No package/version assumed supported based on candidate text. | Chrome address field and actual results on the target Chrome version. |
| Explain this screen | Explicit supported local observation or selected local screenshot/crop. Private/system windows excluded. | Current foreground, chosen scope, redacted result; no pixels egress. |
| Unlabelled search control | Visual-only hypothesis, optional local OCR/region. User performs the action if semantic authorization is not available. | Correct hint on the target display and graceful abstention; no automatic coordinate input. |
| Front camera capture | Foreground reviewed camera preview, explicit shutter, then separate publish/review. | On-device front lens, cancel/no file, deliberate shutter, decoded saved image and correct orientation. |
| WhatsApp draft | No general recipient selection/injection or sending; review external app/share chooser as available. | Draft only, verified intended recipient, no sent message in the test. |
| Unexpected screen or missing target | Fresh observation, bounded safe alternatives and no replay of an uncertain action. | Layout change, duplicate, delayed UI, popup and interrupted service. |
| Emergency Stop | Cancels pending Arrow action, speech and active task state only. | Try during planning, voice playback, wait, and media review; previously completed actions remain. |

## Setup

The standalone APK does not require Metro, Expo Go, Windows, ADB, root, or PC
pairing. Standard, Nano and Overlay share `com.arrowcompanion.apk` and are
alternatives. An install over an older APK depends on matching signing certs.
Overlay grants, Accessibility, microphone/notification access, camera, and any
provider request remain independently opt-in. Use the existing
[relay setup](../vision-relay/README.md) and
[goal planning disclosure](phone-agent-goal-planning.md) for network AI;
enter the exact HTTPS relay and its access token on the phone. Store provider
keys only on the relay. Model responses and voice recognition on specific
hardware require separate device tests. Gemini Nano needs the Nano profile and
a compatible configured AICore device.

Before claiming release acceptance: verify the exact GitHub ref, source tree,
frozen TypeScript/app/relay/packaging/native results, all ARM64 matrices, APK
packages/signing/ABI/checksums, and both emulator matrices. Publish the exact
source ZIP and links rather than relabelling an older build.

## Specialist integration reports

| Workstream | Integrated change | Evidence | Not claimed |
|---|---|---|---|
| Screen semantics | Selected app/window, bounded hierarchy, role and collection projection, temporary element references, keyboard geometry, exact and scoped semantic resolution, and local counts without screen text. | [Observation contract](phone-agent-screen-observations.md), Kotlin policy and scanner compilation. | Universal Compose/WebView, every custom control, or behavior on untested app versions. |
| Local vision | Ten icon shapes, contrast/topology checks, duplicate and ambiguity abstention, user-approved one-window or crop hint. | [Controlled corpus and reproduction](android-visual-perception.md): 58/60 Adwaita and 42/48 SDK positives; all 114 unsupported variants abstained; zero wrong labels. | Full icon list, arbitrary image grounding, a live phone latency benchmark, or visually triggered input. |
| Planning | Bounded local draft grammar for English, Hindi and Hinglish; optional reviewed HTTPS draft; clarification, exact re-resolution, and safe detours. | [Goal plan setup](phone-agent-goal-planning.md), Kotlin and production component checks with simulated provider/bridge. | A live provider exercising a generalized autonomous execute/replan loop. |
| Execution and media | Existing semantic reviewed tap, scroll and safe search text; Android app/picker handoffs; visible native Camera2 front lens; explicit shutter, review and verified published JPEG. | [Phone Agent and camera](phone-agent.md), Java compile, lifecycle and camera manifest guards; a separate synthetic lens scenario in emulator CI. | Background camera, silently granted permissions, generic gestures, rear/front switching within one external camera app, or real OEM camera behavior. |
| Verification/recovery | Exact ticket/window validation, stable two-scan evidence, typed-field/directional-scroll and toggle checks, generic navigation reported as observed rather than task success; uncertain action never replayed. | Kotlin proof/plan tests and isolated Android catalog test driver. | External-app side effects that Arrow cannot observe or reverse. |
| Voice and UX | Discoverable Android permissions and Phone Agent controls; one contextual follow-up from a still-current draft; front-camera review command, exact app review, live phase/progress and emergency Stop. | React product component tests and native Island policy checks. | Continuous background voice interaction, OEM/human recognition rate, or a persistent private activity log. |

## Remaining development and device checks

- Record real compatibility for the OEM camera and chosen app/locale/version;
  explicitly verify YouTube results and playback, Chrome search, and authorized
  screen reading. A working widget/tree varies by Android and app revision.
- Measure icon accuracy and OCR on a consented, unseen device corpus, including
  custom WebView/Compose labels, rotations, keyboard, split windows and themes.
  Extend icon classes only with controlled negative and real-device evaluation.
- Add official, app-supported integrations for destinations such as browser
  search and draft-only sharing where their public interfaces provide the
  needed controls. Generic cross-app recipient entry, unsupervised gestures,
  private-app automation and security bypass are out of scope.
- Expand supported reviewed workflows, local task explanation, automation-free
  visual hints, configurable privacy restrictions and transparent history
  without collecting private screen text. Do not market unmeasured wake/voice
  accuracy, unrestricted accessibility automation or remote visual processing.
- Complete one consolidated device session using the
  [physical checklist](assistant-continuation.md#permission-setup-and-one-physical-device-session)
  and the scenario witnesses above; include camera permission denial, blocked
  sensor privacy, cancel before capture/save, and verified image readback.
