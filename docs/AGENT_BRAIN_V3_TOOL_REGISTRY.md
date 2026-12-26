# Arrow Agent Brain V3: callable skills and evidence

This is the contract for the Android product, not a list of commands a model may execute. Different owners expose different capabilities. A disconnected service, inaccessible screen, missing picker, expired account, or missing foreground editor removes its capability. **An enum member, app catalogue entry or model listing is not evidence of support.**

## How a call becomes a result

1. A deliberate Buddy turn or a foreground, user-operated tool supplies the request. WakeBuddy routes emergency Stop before ordinary work. Exact simple requests stay on device. Tool inputs are validated against closed vocabulary, type, scope and fresh ownership, never evaluated as code.
2. BuddySkillRouter.direct/creative classifies non-device skills against real handlers. For drawing/teaching it emits **only** the kind and user's bounded, sanitized, locally recognized subject. A private in-memory ticket is bound to expiration, Stop epoch, foreground/unlocked state and a single nonce. The app URI contains only that nonce. Expo consumes it once and revalidates the exact two-key draft. No prompt is written to storage or sent on receipt.
3. AgentBrain, DeviceBrain, DeviceActionPolicy and PhoneAgentService own device selection, current observations, user review and dispatch. A model may nominate a listed **index**, not an intent, executable instruction, new permission, app, free text or coordinate.
4. A screen/scene/session change revokes actionable references. Result type distinguishes user clarification, proposed request, dispatched OS handoff, verified outcome, unsupported and canceled. An ActionResult can carry task/action/session, source observation, expected result and after-evidence. Skill-specific results continue using their native owners; there is no universal blind dispatcher.

## Connected tool families

| Capability / ownership | Actual inputs and execution | Proof, failure and cancellation |
|---|---|---|
| Application launch and contextual search · WakeCommand, VoiceLaunchController, DeviceAppTools | Voice command; known app or a unique allowed installed launcher; query is the user's own. On a combined task, select the app and review subsequent steps; no model needed for ordinary launches. | Checking a returned intent is insufficient. Native BuddyWindowProof checks the expected foreground/window if permitted. Ambiguous, unsupported, interrupted, or changed apps do not verify. |
| Public navigation / selected-app reasoning · AgentBrain, DeviceBrain, PhoneAgentService | An approved app/session, non-private live semantics and a registered local/remote selection. Each cross-app UI action is reviewed. Goals are current public controls, not arbitrary screen text. | Screens, offered controls, policy, window identity and expiry are checked again at review and dispatch. No unattended or coordinate-based activation. |
| Screen help / finding eligible elements · AgentBuddyScreen, AgentGuideLabels, AgentVisualPerception | Visible, user-started, scoped observation. Permitted roles, geometry, local OCR, or corroborated capabilities only. | Guide can explain or highlight a current target. Unknown/ambiguous or private/protected data are not reported as recognized controls; finding a visual icon does not grant permission to activate it. |
| Press / scroll / search / media · DeviceActionExecutor, DeviceActionVerifier, AgentChannel, AgentActionProof | Verified selected-app target and verb, validated search-field input, supported YouTube/channel/player evidence. Agent 1’s ChannelObjective decomposes a requested latest-channel or ranked result → matching player objective without a provider. Agent 4’s DeviceScrollSearch permits at most three individually reviewed scrolls, requiring fresh directional and goal visibility receipts; previous-media action requires a live eligible control plus separately advertised expected title. Spotify/Maps/Chrome do not inherit YouTube-specific semantics. | Stable after-observations rather than a successful API return. Opening a result is not playback. Missing target, unexpected popup/rotation or absent playback proof cannot become success. |
| Draft communication and dialer · BuddyContactActivity, DeviceIntentReview | User deliberately selects an OS contact; exact recipient/content and destination reviewed locally. Launch the supported external draft/dialer only on approval. | Handoff is not transmission. No contacts enumeration, send or call on a model's instruction. Cancel before handing off; do not describe an already completed action as undone. |
| Camera / selected media · AgentMediaActivity, AgentMediaPolicy | User opens visible camera or system picker, acts deliberately, then reviews the selected result; sharing is separate. | Validate result URI and user action. Cancel means no new sharing; opening the camera is not a capture. Media/remote-analysis consent is independent of navigation. |
| drawing.review · WakeBuddy → BuddySkillWorkspace → SketchSession | Local final transcript, reviewed exact subject. Explicitly open supported offline car/geometry/diagram or use the optional existing SketchGenerationPanel, editing the prompt before any send. | A real editable DrawingScene, not external storage/export. Save, export, and sharing stay separate. A draft receipt never claims rendered Android pixels. |
| teaching.review · WakeBuddy → BuddySkillWorkspace → BoardSession | Local final transcript, reviewed subject. Exact supported formula or named built-in diagram goes to interactive lesson; unsupported subjects may open the existing reviewed TeachingRequestPanel. | Actual TeachingLesson and whiteboard cursor; generic examples display their parameters. No invented video moment. Stop cancels a pending draft; an opened document belongs to the active editor. |
| teaching.excerpt · BuddySkillRouter → VideoExcerptPicker / TeachingRequestPanel | Current/previous is a request for evidence, not evidence itself. User supplies permitted WebVTT/SRT and an observed player time; a previous request previews the preceding supplied cue. Optional explicit Hindi locale. | No automatic screen/audio capture, translation or cloud request. No preceding cue → abstain. Selected formula → explicit interactive local plot. Other explanation requires a separately reviewed text request, bound to that cue. |
| scene.create-or-teach / scene.reopen / editing · BuddyScene, UniversalCapabilityBinding, SceneToolSession | App's own viewer; explicit reviewed topic/project; specific operations require bound foreground session, scene/object IDs and expected revision. Select, focus, recolor, undo, save, export etc. require the appropriate current owner. | Native presented revision/receipt for render-backed results. A model-generated plan is not rendered output. No general cross-app 3D mutation or silent export. |
| organizer.draft and reminders · BuddyOrganizerDraft → OrganizerVoiceDraft, LocalOrganizer, OrganizerReminderModule | Local voice draft → editable review; save/schedule only with separate confirmation and available OS capability. Timer/calendar editor handoff are separate routes. | Saving an item does not mean an alarm exists; OS registration is not future delivery. Cancel review without losing saved data or claiming unscheduling. |
| organizer.find-note · BuddySkillRouter → BuddyNoteLookup | A local recognized note-search query is reviewed in Arrow, then read once from the existing encrypted organizer. No read on mount; disabled/private or unavailable memory abstains. | Only matching note titles in the foreground, never reminders or other memory. No write, export, relay, voice readback or follow-up grant. Stop/focus loss/owner change and repository privacy mutations revoke a pending result. |
| State / preference / taught workflow · BuddyTaskContext, BuddyPreferences, AgentLearnedRoutes, TabDemonstration | Scoped verified app/task context; explicit opt-in for reviewed preference or named, verified demonstrated workflow. | Conversation history is not an actionable element handle. Replay must re-resolve the current layout/review, and refuse stale references. See AGENT_BRAIN_V3_MEMORY.md and the responsible agent report. |
| Cancellation · native service/Buddy and foreground assistant participants | Deliberate Stop, task timeout/revocation, service/lifecycle loss or replacement. | Invalidate leases *before* asynchronous callbacks; disconnect selected provider; no automatic replay, backend change, undo or fresh private screen read. |

## Provider boundary

- **Local:** app launching, destination recognition, supported semantic playbooks and local sketches/lessons can use no inference request. A broad app name mapping does not mean that app has verified deep workflows. App-specific evidence gates, allowlists and ambiguous-result abstention are intentional.
- **Selected ChatGPT planning:** existing PhonePlanning registration binds the user's registered account/model, plan-available capability and unexpired authorization. A consumer plan or model name alone is not invocation proof. If unavailable, use local guidance or return a clear limitation. Do not extract browser credentials or substitute a paid route. Voice model nomination has no screen view and cannot perform the suggested tap.
- **Selected navigation relay:** user-configured HTTPS endpoint with path /v1/chat, selected supported backend and an existing relay access token, not a provider API key. No redirects or automatic failover. Each navigation request previews the exact bounded prompt. The payload is the known public goal/menu labels, never a screenshot, foreground identity, user search, node resource ID or arbitrary screen instruction.
- **Native reviewed navigation alternatives:** 1–12 offered candidates, response exactly one object with integer choice. The native relay enforces UTF-8, exact bounded NDJSON events and a complete terminal line (no duplicate fields or trailing events). Zero is a legitimate abstention, while an unlisted integer, duplicate keys, extra instructions or bad framing are a provider failure. One active request, max six attempted sends/8,192 UTF-8 prompt bytes per navigation handle, 10-second hard deadline; charge attempts to the local budget whether or not the service succeeds. Prompt byte counts are not billed-token measurements. Stop/revocation drops late callbacks. A 429 does not trigger a retry on another provider.
- **Creative/teaching relay:** always a separate, editable, exact content/recipient review. On-device study creation does not imply permission for any remote processing. Local/manual or Nano text, account chat and live voice have different capability checks; no universal interchangeable provider for every tool.
- No live personal account, actual provider cost, third-party app layout, real speech, physical rendering, device notification delivery or secure-window bypass is established by these registry fixtures. For the exact candidate and verification level use the V3 test/build report.


## Conservatively counted callable registry entries (post-continuation)

Count unique IDs/operations, not aliases, app mappings, instances or documentation rows. The production native `BuddySkillRouter.Skill` has **7** actual routes: `organizer.draft`, `organizer.find-note`, `scene.reopen`, `scene.create-or-teach`, `drawing.review`, `teaching.excerpt`, `teaching.review`. The generic `AgentBrain.Tool` currently declares 9 members, but the production `DeviceBrain.candidates` and `BuddyVoiceChoice.observe` issue only **4** distinct values: TAP, FORWARD, BACKWARD, OPEN (the last is a *nomination*, not an OS launch). Together these are **11** distinct registered/routed entries under this narrow definition. The other 5 enum values are not model-callable through those adapters; specific reviewed search/media/back routes and separate creative/organizer editors use their own native or foreground contracts. This is not a count of every UI action, installed application or capability enum.

### Continuation native workflows (conditional availability)

- A separately reviewed, already verified owned Search field can now submit
  through its advertised Android ACTION_IME_ENTER only in trusted Maps or
  Spotify, exact owned resource namespace, current matching user query,
  focused single-line input and same authorized app/window. Require actual
  independent matching indexed result evidence twice, after keyboard dismissal.
  It is not a global Enter, arbitrary app form sender, or claim of a new
  network request. Unsupported native action means manual submission.
- New typed local goals: exact named video in YouTube's verified search;
  exact Spotify artist/album and Maps place detail. Every app/inspection/
  action review remains scoped and one-use, and detail evidence is separate
  from playback or starting navigation. No model-generated tap or query.
- Expiring prior public app return and historical search reentry require
  exact current proof and review; no stale element/automatic query replay.
  Window-event fence rejects observed away/back within the reviewed interval.
- The generic provider registry remains 4 emitted planner values plus 7
  directly routed non-device skill IDs. New native submit is a separate
  conditional execution path, not an additional generic model tool.

### Shared structured-provider boundary

The JS `providerJSON` decoder enforces each consumer's bounded source, nesting depth and field count before accepting any model object. Duplicate decoded keys (even escaped spellings or repeated equal values) fail closed. It is called directly by the selected relay event reader and real reviewed goal, multi-app, workflow, teaching, sketch, 3D-plan and direct text-model envelope parsers. This does not change the existing separate action policies, provider destinations or schema validation. The editable phone-goal transport is limited to 18 seconds; the owning sketch/lesson/goal review surfaces safe typed provider diagnostics, with no raw upstream error, automatic fallback or extra provider call. This is reliability work, not a new model-callable tool.

### Version 21 scoped provider, continuation and Maps preview

Production Buddy fallback no longer sends the complete catalogue of possible
public tabs to the selected model. An explicit local-read review first samples
the selected allowed app/window; only uniquely eligible, bounded canonical
public choices are presented in a second separate model review along with
the exact user utterance. One model nomination only, no raw screen/private
data, no model-defined operation, no automatic alternate provider. Fresh
same-scope observations precede provider approval, returned nomination and
local native review. No selected session or changed/stale scope means abstain.

A verified incomplete public detail or channel-to-latest task before any next
action approval/attempt may leave a short-lived typed local continuation.
Explicit “continue previous task” needs fresh native source proof and new
separate review. Never resume a pending/uncertain external side effect.
Stop, service interruption, app/window/permission change, replacement,
private mode, expired or consumed checkpoint invalidates.

For Maps, only a verified prior public place in local opted-in Buddy context
can mint a 30-second one-use DirectionsSource with user-provided destination
and scoped scalar metadata (not a stored accessibility page). “Directions
from [explicit public landmark]” rechecks that place locally after review,
then offers exact from/to and Maps-online disclosure for separate user
approval. The Android trusted Maps route-preview handoff never requests
current location or starts navigation. Two independently observed matching
endpoint controls plus route preview evidence prove only that preview,
not geocoding identity, traffic, route accuracy or actual navigation.
Unsupported UI results in handoff/unverified status. This is a reviewed
native workflow, not another generic model-executable operation.

All shared reviewed JS provider routes now reject malformed/duplicate-key
bounded structured responses; typed fixed transport notices replace
untrusted upstream text, no silent provider substitution. Exact tool count
remains 7 directly routed Buddy skill IDs plus 4 emitted generic planner
verbs; distinct conditional native handlers and user-reviewed intent
handoffs are not simply additive model tools.
