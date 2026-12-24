# Arrow phone planning v1

Base commit `22027f6`. Integration branch `integration/brain-device` combines Brain `2473d57` and Device Engine `672c92a`. This continuation starts from the pushed combined checkpoint `89f5fe0`. Kotlin package `dev.arrow.apk` in the Android phone guide module.

## Shipped paths in this branch

* ChatGPT settings offers **Use for phone navigation** after sign-in. The selected catalog model is bound to the exact current registration in memory (including when a different account chooses the same model name). Model-consent cards expire after 30 seconds, and goal-consent cards expire after 12 seconds. Closing settings, clearing the grant, signing out or turning this off revokes access. Sign in again after grant expiry.
* For a local hands-free draft, choose the app and **Assist with approval**. When a supported navigation control is missing, **Preview AI navigation** offers a choice among public navigation labels. Choose **Send once** to share that preview with OpenAI. Review each tap. Explicit relay configuration takes precedence. Guide and automatic mode do not use this provider.
* This route sends neither screenshots nor the search query. It is distinct from the broader conversation loop below. Existing Buddy shortcuts do not automatically enter that loop.

## Trying selected-app AI navigation

1. Use the Overlay build and enable Phone Agent accessibility and display-over-apps permissions. For spoken requests, start Buddy before opening Settings.
2. In Arrow Settings, sign in to ChatGPT, select a model and turn on **Use for phone navigation**. Open Phone Agent there. Select **Choose app for discovery**, choose one supported non-system app, select **Review selected app**, then **Start reviewed discovery**. This path is always Assist with approval and has no prefilled steps. Open the chosen app.
3. Ask Buddy “Open Videos”, “Open Library” or “Search kholo”. Alternatively select **AI navigation** in the discovery panel. Supported destinations are Search, Library, Videos, Albums and Downloads.
4. Confirm the public goal and OpenAI model. The adapter only sends the chosen public destination, approved navigation vocabulary and step outcomes. App package, identifiers, input contents and screenshots stay local. Each goal is independent. Up to three model decisions are allowed within 90 seconds and the remaining Assist session deadline.
5. Review each native tap separately. A fresh observation must match the selected control and the current session. Intermediate steps require the destination control to appear. Completion requires an editable Search field or the selected destination, with independent re-observation. If the app does not expose these semantics, check it manually. Stop cancels pending work.

The discovery adapter handles reviewed navigation taps in one app. System media pause and reviewed YouTube requests use separate local paths. This does not connect arbitrary phone use, messaging or calling to the model.

## Device Engine handoff

Dots owns the DeviceEngine interface, observation, action policy, confirmation and proof. `DeviceBrain.kt` adapts native Assist discovery to `AgentBrain.Device` on the integration branch. Keep the executor's coroutine API. The brain is synchronous on a dedicated worker. Marshal Android service operations through the device queue and enforce timeouts there. Never wait for a network call on the UI thread.

1. `observe(session, goal)` returns a new Frame for the selected, permitted app. Use an opaque observation ID, local screen fingerprint, public app label and up to 32 redacted Options. Return null if out of scope. An Option key is a one-use local handle to a specific device action and arguments. Use a short public label, never raw trees, contacts, input values, IDs, urls or private content. A SEARCH option binds the exact user-approved query locally.
2. `execute(request)` resolves the key only in that observation. Map session, action and observation to DeviceActionRequest identifiers. Revalidate scope, foreground, cancellation, safety and freshness immediately before dispatch. Never treat model output as consent. Return the exact original request and a verified outcome. Only NO_CHANGE, TARGET_NOT_FOUND and STALE_OBSERVATION permit bounded replanning. Ambiguous execution returns EXECUTED_UNVERIFIED. Confirmation stops the turn with REVIEW. Keep the actual confirmation in the engine.
3. `goalMet(goal, latest, observation)` must independently prove the final destination against the current screen and the last receipt. Return false if stale, ambiguous or unsupported. A successful tap alone is insufficient.
4. `cancel(session)` tombstones the session immediately, clears pending approvals and prevents new dispatch. Report already-dispatched work honestly.

## Voice and Buddy handoff

The voice owner supplies final transcripts and owns speech lifecycle. Use a fresh brain after explicit cloud consent for sharing goals, recent turns and public options with the chosen provider. Navigation preview permission alone is insufficient. Keep one instance across follow-ups. Do not route partial transcripts, screen text or spoken confirmations into new tasks.

```kotlin
// After separate conversational planning consent, on a worker
val approvedSelection = PhonePlanning.selection() ?: return // capture while displaying consent
val brain = PhonePlanning.brain(deviceAdapter, approvedSelection) ?: return
val result = brain.turn(finalTranscript)
// At Stop, timeout, lock, provider change or session end
brain.cancel()
```

COMPLETE requires goal proof. CLARIFY asks the user to disambiguate. REVIEW hands off to device confirmation. UNVERIFIED, FAILED, BLOCKED and LIMIT are never successes. BUSY rejects concurrent turns. Start a new authorized session after cancellation or expiry. History retains up to three verified goals and target descriptions in memory. Bound each session to eight turns with a 90 second idle limit. Each turn allows at most ten decisions, nine dispatches and two recoverable failures.

## Validation and limits

Run `bash scripts/ci/run-arrow-tests.sh /tmp/arrow-tests`. AgentBrainTest uses simulated app transitions and model responses, including reordered options, stale screens, mismatched evidence, interrupted inference and incomplete goals. It does not exercise a live account, the live service or a physical phone. No direct code import from OpenPhoneUse. The observation and numbered-choice pattern references joungminsung/OpenPhoneUse at db3a107. Existing Arrow transport and local action policy remain authoritative.

## Follow-up searches and recovery

After Buddy dispatches a YouTube, Spotify, Maps or Chrome command, the next tap can use a plain search phrase within 60 seconds. Only the destination enum and dispatch time survive a manual turn. Explicit commands take priority. Controls, session close, a non-searchable launch or consuming the hint clears it. This path does not upload a prompt or turn on continuous listening.

With verification enabled, the selected package and window must match at recognition and again after the three-second countdown. A changed window cancels the search. Without foreground evidence, the user must tap a preview of the destination and query within 12 seconds. A preview with clipped text cannot be approved.

For Dots, issue a new observation ID on every observation, including unchanged screens. Keep the fingerprint stable for equivalent screens. Numbered choices can have gaps after a failed action or a duplicate label. Distinguish same-role controls using approved public context or omit them. The planner excludes ambiguous controls and only sends eligible options to the model.

Physical checks pending

1. Open YouTube via Buddy, tap Buddy again within a minute and say “Search Ronnie Gaming”. With verification disabled, approve the visible destination and query. Confirm the actual result on the phone.
2. Repeat with verification enabled and Phone Agent connected. Switch to another app during the countdown and check that no search starts.
3. Try a delayed follow-up, a different explicit application, Stop and an expired preview. Check that no stale action runs.

## Reviewed YouTube commands

On the Overlay build, enable Phone Agent and start Buddy with local verification. These two commands use local accessibility metadata from the focused, signature-checked YouTube app. Each asks first to inspect the screen and then to approve the named action. The latter approval expires in 12 seconds and only applies to one click. The app re-scans before dispatch and looks for two matching destination samples afterwards. Stop cancels future work. It cannot undo a click already dispatched.

* Say “Open his channel”, “Open the channel” or “Uska channel kholo” while the search results and query are visible. Arrow matches the visible query to a uniquely named channel control. It uses no remembered name, screenshots or remote model. Multiple results with identical labels, a video byline, an unrelated title and unsupported layouts should produce no tap.
* Say “Play his latest video” or “Latest video chalao” from a supported channel page. Arrow offers the Videos tab and then Latest when they are unselected. Each transition requires a separate tap approval and two matching samples with the same channel name. The list must expose row zero. The target is the first identifiable video row, and the preview shows its title. Verification looks for the same title in the player and a pause control. This is UI evidence only. It cannot prove audio output.

These are targeted follow-ups, separate from the general Device Engine adapter. The selectors in AgentChannel.kt are hypotheses covered by synthetic accessibility pages in AgentChannelTest.kt. Validate the IDs, roles and layout on a real YouTube installation before claiming device support. A different layout or a missing control should result in a refusal or unverified result. Exercise switching apps, changing the search, sorting by Popular, scrolling past the first row, pressing Stop and allowing the second preview to expire. Confirm no click is made on an unrelated screen.

## Android media pause

Say “Pause it”, “Pause music” or “Pause karo” on a new Buddy turn. The microphone releases focus first. A visible cancellation delay lets the player resume. If Android reports active media in normal audio mode, Arrow sends one PAUSE key press to the system media session. This is device-wide. It never sends a play/pause toggle or retries a dispatched key. Android audio becoming inactive is evidence of silence only. It cannot identify which player paused. Test with phone calls, Bluetooth, no active player, multiple players, cancellation and a delayed resume on hardware.

## Continuation verification

- Prior integration commit `89f5fe0` succeeded in the ARM64 manual build (run 51399645633). Real x86 instrumentation (run 51399651542) failed at the Java fixture’s reflective Kotlin `Function0` lookup. Logs also confirmed the separate emulated front-camera test passed.
- The replacement launcher driver is compiled only into the disposable emulator target, calls production Kotlin functions through typed calls, and uses independent real foreground/approval/cancellation assertions. ARM64 verification rejects the emulator-only classes. No production test service or permissions are added.
- The expanded catalog fixture requires two separately approved actions (Menu then Videos) and two independent matching observations per effect, rejects a duplicate control introduced after planning, and checks no dispatch before a cancelled review. Model decisions and approvals in this fixture are synthetic; Android views and clicks are real in AVD CI.
- The planner can prove an already-open supported destination using two fresh observations without dispatching or contacting the model. Closed public Search aliases in English/Hindi are normalized locally, duplicates fail closed, and recovery only occurs on confirmed no-dispatch failures. Native UI grants bind to the exact registration and current Assist session; late callbacks and Stop cannot grant action authority.
- Buddy manual and conversational search routes share the same contextual foreground checks. Search results require two samples, conflicting latest/sort or playback indicators cannot count as success, and pause does not toggle playback.
- Push workflows on this integration branch build ARM64 Base, Nano and Overlay and verify fresh Base and Overlay emulators; no release publication. Live service authentication, actual third-party YouTube layouts, physical microphone/audio and handset behavior are not established by host fixtures, compilation or AVDs.
- First continuation CI (`dbeceea`): all three ARM64 profiles passed (51424524362). Both fresh AVDs reached `REVIEWED_CATALOG` after the typed launcher and failed during initialization; actual Overlay log reported `ExceptionInInitializerError`. Reproduced a production planner initializer defect independently using ICU 76: unescaped `}` in the strict JSON-choice regular expression returned `U_REGEX_RULE_SYNTAX`, while the escaped pattern compiled. Android uses ICU regex rather than the host JDK regex engine. Escape the closing literal brace, retain strict choice grammar and add an ART parser assertion before the reviewed catalog. Add bounded exception types/frames to synthetic instrumentation reports without logging screen content or cause messages. Rerun all five jobs; still no physical-device claim.
