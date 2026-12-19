# Freedive reference integration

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
