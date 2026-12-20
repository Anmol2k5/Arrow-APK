# Freedive integration

## Live ink in Sketch Studio

Open **This Phone → Skills → Open Sketch Studio → Generate an animated sketch**.
Choose **Try offline sailboat** for an animated local sample. The sample uses the
same curve and timing code as generated sketches. It requires no provider.

For a new sketch, select **Live ink**, enter an idea and relay settings, review
the prompt and send. Each complete row can appear before the full reply arrives.
A buffering provider may deliver all rows together. Use **Shapes and labels**
for text, arrows and other structured marks. That mode plays after validation.

**Use this sketch** becomes available only after the entire reply passes validation.
**Replace current sketch** adds an undoable edit. Individual strokes can then be
edited, saved, exported or discussed with **Explain my sketch**. Stop, interrupted
responses and malformed data leave the original board intact.

The TypeScript adaptation of [Freedive's drawing code](https://github.com/LarryWg/freedive/tree/5eb6c7730e2d2f37c747ce27b9c1dc9cf32da945/src/control/kotlin/dev/freedive)
uses InkStream row buffering, InkDrawing cubic tangents and InkLine duration
estimates. Arrow uses its own six colors and constant-width paths inside a
centered square. Up to 32 rows of 2–24 points and 192 points in all fit within
the existing editor and renderer budgets. This feature draws inside Arrow
and adds no device-control permissions. See [license](../THIRD_PARTY_NOTICES.md).

## Earlier architecture review

Baseline: released Arrow test build at
`63d625f7fe0fc04b994dd5ba459e0744e16a37c0` (tree
`5b9245d1ec0c7f118cd33e267bc660d91f825414`). No PC integration or package
identity was replaced. The source reference was pinned to Freedive
`d1e666ce5cb746664aa96237515988d796b8e671` and inspected without running its
build, smoke tooling, account flows, or agent.

| Reference area | Findings and Arrow implementation |
| --- | --- |
| AgentRun, AgentAction, AgentJournal, AgentScreen, AgentLaunch, AgentPreferences, AgentStream, AgentVision | Reference separates observation and preview/dispatch and records bounded run history. Arrow independently adds a deterministic foreground countdown with pause/resume, expiry, bounded history, and measured completion. It does not dispatch model commands or store screen evidence. |
| ControlActivity, ControlCommands, ControlPlan, ControlRunner, ControlService, ControlStep, ControlTarget, ControlTree | Reference has full Accessibility device-control runtime. Arrow keeps its earlier opt-in read-only Bluetooth service: no expansion to arbitrary apps or automated taps. The Clock guide reviews a supported system launcher and finds the exact Timer label dynamically in user-imported screenshots via local OCR. Ambiguous or absent matches require manual observation; Arrow never sets a timer in the Clock app. |
| AgentStrip, Answer, AnswerOverlay, AnswerPlacement, ControlPanel, ControlViews, VisibleSelection | Reference separates placement/drawing from screen selection. Arrow has an original compact movable/snap-edge assistant restricted to its own app window, with alternate accessible controls, explicit stop and no external overlay privilege. |
| LiveFeed, RealtimeChannel, ModelSettings, ModelTransport, NamedTarget, PhoneModel, PlannerClient, PlannerInput, PlannerJson | Reference separates model transport, planning and observation scopes. Arrow adds opt-in turn-by-turn foreground speech with locally edited transcripts and explicit Send; only fresh completed replies from that session may be read aloud by an installed offline voice. No raw voice streaming, screen feed or consumer account session reuse. DeepSeek and owner-hosted compatible runtimes are explicit, no fallback. |
| Manifests, Android resources, Gradle variants, unit/instrumentation, device and performance docs | Keep Arrow Expo native module and generated-Android architecture; preserve the ARM64 verification gates. Borrow regression criteria (freshness, unique targets, lifecycle cancellation, permission isolation) rather than copying upstream tests or claiming their device/performance results. |

## Capability boundaries

- Separate policies for screenshot scope, microphone session, provider
  destination and explicit handoffs. Text shown by a screen or returned by a
  model never grants app permissions or a launch/tap.
- User-triggered screen observation remains either a narrow read-only
  Bluetooth Settings inspection or OCR on an imported, selected crop. No
  generic accessibility tree, cross-app input injection, app-wide screen
  recording, continuous screen/voice stream or system-wide overlay.
- External Clipboard, share, Clock and app handoffs are OS-mediated and
  user-initiated. No credentials, OTPs, payments, or security-critical tasks
  are performed autonomously.
- [Google Play AccessibilityService rules](https://support.google.com/googleplay/android-developer/answer/10964491)
  distinguish narrowly scoped behavior from automatic model-driven initiation,
  planning and execution. The Freedive control runtime is not a drop-in
  permission, security, or distribution solution for Arrow.
- Personal-development Inspector flag is separate from the optional
  Gemini Nano build flag. Neither asserts Play approval or real-device proof.
