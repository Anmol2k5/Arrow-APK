# Voice Buddy integration and validation

Use the **Overlay** ARM64 test APK on Android 13+. Standard and Nano omit the
microphone service. A rebuild is required. This branch leaves Phone Agent,
the planner, execution, accessibility and model code untouched.

## Operation

- Allow microphone and notifications in Android settings, enable the wake
  notification channel and grant display-over-other-apps access. Start from
  the visible app. The default remains silent until Buddy is tapped. The local
  tap-only setup screen also offers **Start and listen now**. Wait for the
  waveform and haptic ready signal before speaking.
- In wake setup choose a language and 8, 12 or 20 seconds per turn. This is a
  ceiling after readiness, not a guarantee that the recognizer will wait.
  Android can endpoint earlier. After endpoint there are four seconds to
  receive a final. Partial speech updates feedback but never launches anything.
  The capsule doesn't echo unreviewed transcripts into another app.
- English (India) and Hindi use en-IN and hi-IN. Hinglish requests balanced
  switching between both on Android 14+ with local recognition. Install both
  offline packs. Vendor implementations may ignore or reject switching. On
  Android 13 the mixed option starts with English (India). Choose Hindi for
  predominantly Hindi speech. System-provider mode is separate, tap-only,
  and may send audio to that provider.
- Enroll three Hey Arrow examples if desired. Enable Hands-free explicitly
  for a session. The existing detector uses local acoustic matching, not a
  continuously running cloud recognizer. Wake activation is not authentication.
  Stop ends the service. A force stop or process death requires a fresh start.
- Keep talking allows up to six turns or three minutes. Camera ends that
  conversation, and playing media suppresses automatic follow-ups. Tap to
  speak after playback stops. Android may silence the mic during other
  recordings. Close competing recorders and tap again. Check the privacy
  switch, app permissions and offline language if the error persists.
- Drag the face to reposition. Hold for controls. Pause drops the current
  turn and disarms wake listening. Resume restores the previously selected
  mode. Stop remains accessible on the capsule and in the notification.
  Notification Pause terminates the service and requires a visible restart.
- Say Stop to end Buddy or Cancel to discard a turn. Optional local countdown
  listening only accepts vetoes while reviewing a single command. It never
  grants approval or forwards partial text. It is best effort. Use the
  visible Stop button if media, language or microphone availability interferes.
  No always-on voice interrupt during arbitrary agent execution is implied.
- Optional brief offline status cues are for eligible single-turn results only.
  No prompts while wake or follow-up listening is armed, during media playback,
  or on camera transitions. Tap to interrupt playback. No raw speech is saved
  by the new session code.

## Proposed handoff for Phone Agent review

BuddySession is package-private, owned by WakeBuddy on the main thread.
One service instance holds a random session ID across activity recreation,
app switches and retries. Each listen attempt group has a monotonically
changing turn ticket. Drop callbacks from old IDs or tickets.

The Events seam has onVoiceCommand(sessionId, transcript), onCancel(sessionId),
onPause(sessionId), onResume(sessionId), onConfirmation(sessionId, approved).
The current production sink is intentionally inert. The test mock exercises
the events. No second executor receives a copy of the existing local route.
Before binding, agree on exclusive routing, who owns an active task after
handoff, and binding approval to a specific pending request. Do not forward
commands to both paths. Never authorize an action from a partial, timeout,
state update, notification or wake match.

Proposed states are IDLE, LISTENING, THINKING, EXECUTING, AWAITING_CONFIRMATION,
SUCCESS, ERROR and STOPPED. The future adapter must marshal to the main
thread and check session and turn ownership before updating feedback. State
is informational. Existing local reviews remain authoritative. No third-party
agent can call into this private seam.

## Test matrix

Run bash qa/wake/test-invariants.sh and bash phone-guide/tests/voice-launch/run.sh.
With dependencies installed in mobile and qa/teaching-component run the
check-buddy.cjs, check-island.cjs and check-voice.cjs scripts there using Node 24.
These tests use fake boundaries or pure logic. The following device checks
are pending and should record Android version, language packs and provider.

| Device scenario | Expected observation |
|---|---|
| Deny mic, grant, start immediately | Actionable recovery, fresh explicit start, ready signal, one final |
| Switch apps, Home, rotate and restore Arrow | Single capsule, single mic owner, no duplicate submission |
| Open YouTube, ask a follow-up | Same session while quiet, no automatic mic over media |
| Start Camera recording before a turn | Bounded retries, no replay, release Camera and retry |
| Interrupt a pending launch | Cancel by tap or opt-in voice during countdown, no late launch |
| Pause, resume, stop while listening | Mic released, Stop wins over callbacks and retry timers |
| Repeat sessions, screen lock, revoke permission, force stop | New session ID on restart, no silent resurrection |
| Quiet and noisy English, Hindi and Hinglish | Check first syllables, endpoint, switch latency and false wakes |
| Drag, large fonts, reduced motion | Reachable Stop, visible response and no continuous idle animation |
