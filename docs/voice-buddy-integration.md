# Voice Buddy integration and validation

Use the **Overlay** ARM64 test APK on Android 13+. Standard and Nano omit the
microphone service. A rebuild is required. This branch includes the existing Phone Agent integration from
`integration/brain-device` at f4df8c9. Voice calls its existing interfaces.
The shared planner and executor contracts are unchanged. PhoneAgentService now
selects the reviewed provider and can propose an existing native review for an
exact public control. The voice setup bridge is additive.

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
- Say Stop to end Buddy or Cancel to discard a listening turn. Direct app
  and search commands dispatch immediately after the final result and local
  checks. There is no undo window. Context, multi-step plans and Phone Agent
  actions still have separate review rules. Stop cannot undo dispatched work.
- Optional brief offline status cues are for eligible single-turn results only.
  No prompts while wake or follow-up listening is armed, during media playback,
  or on camera transitions. Tap to interrupt playback. No raw speech is saved
  by the new session code.

## Local commands and reviewed cloud navigation

Android transcribes speech. Direct launches, supported searches, media pause,
screen questions and YouTube channel actions have local routes. Enable verification
and connect Phone Agent to try “Open YouTube”, “Search for astronomy”, then
“Open the channel” on supported results. Review each proposed screen interaction.

1. On Android 13 or later, install the Overlay APK. With Buddy stopped, open
   **Voice options → Gemini phone navigation**. Enter your own Google Gemini
   API key and an available model ID that supports structured JSON output.
   The initial value is `gemini-2.5-flash`. Availability and free quotas depend
   on the account. Enabling checks format only. Google checks the key and quota
   on the first approved request. Never put a key in the repository or an APK.
2. Tap **Enable**, then start Buddy. The grant is held in native process memory
   for up to ten minutes. Service destruction, process death, or **Forget key**
   clears it. No JS key transfer or disk persistence. Expired or replaced
   credentials cannot approve old prompts. A separately enabled ChatGPT account
   remains available for new requests when Gemini is off. For ChatGPT, start
   Buddy first, sign in via Settings, select **Use for phone navigation** and
   leave Settings mounted.
3. Enable the Phone Agent accessibility service. In Phone Agent, choose an app
   for discovery, review it, start reviewed discovery and switch to the app.
   Try “Where can I see my saved videos?” Buddy shows the normalized text
   and provider. Tap to share it with the displayed provider once. The fixed
   public choices contain no screen text, screenshots or app identity. Avoid
   private speech. Free-tier data may be used for product improvement.
4. For Search, Library, Videos, Albums and Downloads the Phone Agent can plan
   up to three decisions after separate goal approval, using public labels and
   step outcomes. “Open Videos” goes directly to goal review. For 20 other
   destinations such as History, Playlists and Favorites, the model can propose
   one tap if the exact unique eligible control is visible in the selected app.
   Review every tap. Cancel via the face during inference or Stop in the agent.
   A transmitted request cannot be recalled. The existing separate relay for
   prewritten Assist plans retains its own settings.
5. To dictate locally, say “WhatsApp draft I will be late”. Check the preview
   and tap to hand text to the verified WhatsApp app. Select the recipient
   and send there. Drafts are capped at 80 characters and filtered for
   sensitive data. No model call is made for this route. A chosen system
   speech service may still process audio online. If Android cannot verify
   the wa.me domain for WhatsApp, handoff stops.

These paths do not provide arbitrary app automation, contact selection,
automatic message sending or purchases. The other developer's device adapter
retains native approval and proof ownership.

## Proposed handoff for Phone Agent review

BuddySession is package-private, owned by WakeBuddy on the main thread.
One service instance holds a random session ID across activity recreation,
app switches and retries. Each listen attempt group has a monotonically
changing turn ticket. Drop callbacks from old IDs or tickets.

The Events seam has onVoiceCommand(sessionId, transcript), onCancel(sessionId),
onPause(sessionId), onResume(sessionId), onConfirmation(sessionId, approved).
This optional event sink is inert. The live navigation path above calls Phone Agent directly. The test mock exercises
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
| Direct launch and interrupt | No three-second delay after final. Cancel during AI review and check for no late action |
| Pause, resume, stop while listening | Mic released, Stop wins over callbacks and retry timers |
| Repeat sessions, screen lock, revoke permission, force stop | New session ID on restart, no silent resurrection |
| Quiet and noisy English, Hindi and Hinglish | Check first syllables, endpoint, switch latency and false wakes |
| Drag, large fonts, reduced motion | Reachable Stop, visible response and no continuous idle animation |

## OnePlus Nord CE 2 Lite 5G · Android 14 and OxygenOS 14

Use the ARM64 Overlay APK. Keep Arrow visible until Buddy appears. A microphone
foreground service must start while Arrow is in the foreground. Android may
terminate it later. Force stop always requires a manual restart.

1. In Quick Settings turn on Microphone access. Grant Arrow microphone access
   while using the app, notifications including Arrow wake microphone, and
   display over other apps. Start with Hands-free off. Tap the face, wait for
   Speak now and say “Open YouTube”. Check there is no three-second wait.
2. Turn off Microphone access and try again. Check for a privacy hint when
   Android reports mute. Turn it back on, reopen Arrow and restart if needed.
   Disable only the wake notification channel. Start should offer its Android
   settings. Restore it and restart.
3. Enable Keep talking. With media paused, ask “Open YouTube”, then “Search
   for astronomy” after the next listening signal. Try Home, another app and
   Camera recording. Stop the recording and tap Buddy to retry. Never accept
   a delayed duplicate command.
4. Test Gemini separately using the setup above. Use a non-sensitive request
   such as “Where can I find my playlists?” on a screen with a Playlists control.
   Cancel once and confirm there is no action. Repeat and review the tap.
5. Leave Buddy running and switch apps for several minutes. If OxygenOS closes
   it, long press Arrow → App info → Battery usage and look for Allow background
   activity. Names vary across builds. This is optional and can increase battery
   use. Reopen Arrow and tap Start. Stop via the notification and check the
   microphone indicator clears when no other app is using it.

Record which step failed, the exact Buddy message and whether the microphone
indicator appeared. Never include API keys or personal screen contents.
