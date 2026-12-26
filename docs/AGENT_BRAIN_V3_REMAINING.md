# V3 acceptance and remaining work

Status is evidence-based. IMPLEMENTED means a production route exists. LOCAL TEST PASSED means host/controller/component fixture, not live Android. APK BUILD PASSED and EMULATOR VERIFIED and PHYSICAL DEVICE VERIFIED require separate evidence tied to the exact final package. The separate final delivery receipt records actual frozen-source build results. No duplicate old APK is a V3 result.

## Controlled scenario matrix and manual acceptance

Use a OnePlus Nord CE 2 Lite 5G, Android 14 / OxygenOS 14. Start with the signed V3 Overlay candidate (Android-supported install, same app ID and compatible test signer); grant only deliberately chosen overlay, microphone, notification and accessibility permissions. No root/ADB or desktop pairing required for the user. Use a controlled fixture or test account. Never test sending messages, purchases, protected settings or personal screen extraction.

| # | Scenario | Implementation and what still needs device proof |
| -- | -- | -- |
| 1 | Open YouTube, search creator, channel, latest, pause, Back | Native reviewed search, channel/Video/Latest/player proof. Layout/locale/version, actual audio/player and Back runtime remain device tests. |
| 2 | Single outcome “Find [creator]'s latest video on YouTube and play it” | Native typed bounded parent objective. Controller fixtures use multiple creator names and ambiguity; every actual navigation review remains user-owned. No live claim. |
| 3 | Hinglish search, second result, pause, same on Spotify | Typed ranked results or exact search/context transfer. Try a distinct channel, song and ad/duplicate result. No exact third-party media success assumed. |
| 4 | Mumbai then Navi Mumbai, directions | Correct verified query via reviewed replacement/owned-search clear, fresh result inspection. Show route only when evidence/explicit app affordance permits; actual navigation remains reviewed. |
| 5 | Unknown installed app | Unique installed label and foreground proof; unsupported app interface may only provide limited safe clarification/Guide, not generic unattended manipulation. |
| 6 | Delayed list, dialog, changed position | Local role/transition evidence, bounded wait/re-observe, fresh role/window/coordinate-independent target and independent result. Android fixture constructed/compiled; live dispatch/poll timing still unverified. |
| 7 | Manual app switch or rotation | Scope/epoch, window/geometry and observation checks reject stale actions; history versus actionable reference are separate. Try keyboard, overlays, lock, permission loss. |
| 8 | Test contact, prepare WhatsApp draft, cancel | Existing secure contact picker and exact recipient/message review, no send permission/call or delivery claim. Device chooser and cancellation pending. |
| 9 | 3D aeroplane, blue, focus engine, explain, undo, save | Existing native 3D routes retained, first-party scoped skills/Stop strengthened. Fresh GPU and actual Android Files save/reopen remain device tests; CPU evidence is separate. |
| 10 | Supplied video text or transcript, previous excerpt, diagram or 3D | User-selected bounded evidence only, exact supplied timestamp and reviewed handoff; no inference of actual video moment from title, no capture/audio bypass. Supported offline plots/lessons and otherwise explicit provider review. |
| 11 | Opt-in music preference, use, delete | Existing SecureStore-owned setting; projected enum is revocable; visible native review each use. Verify actual Android SecureStore lifecycle, delete/disable and restart. |
| 12 | Stop in each execution state | Native epoch/one-use review and root in-app participants, pending handoffs and late provider/scene receipts. Try real ASR, planning, action review, Android dispatch/verification, 3D and narration. Already dispatched effects are not undone. |
| 13 | Provider disconnect | Native/JS typed failure and cancellation; exact local-supported route can be reviewed, no automatic model swap or fabricated remote success. Test authorized account/relay network offline and restoration. |
| 14 | Repeated speech, response, confirmation | Session/observation/request IDs, proof and duplicate callback controls. Real different device lifecycle and permission race still needs exercise. |
| 15 | Long multi-turn | Host production-policy trace and bounded native goal fixtures, counts recorded in final evidence. Explicit session renewals remain necessary; actual ASR, provider and third-party conversations unverified. |

## Remaining boundaries, not fake features

- General-purpose model-driven dynamic planning across arbitrary unfamiliar third-party screens is not universally available. The current local reviewed Assist engine uses native allowlisted public semantics and bounded task contracts; optional provider only nominates eligible existing options, not actions/permissions. Long arbitrary natural-language instructions, conditional branches beyond reviewed public options and open-ended object references may need clarification. Do not describe this as unrestricted human-level phone use.
- Real application screen variations, IME, device-window behavior, playback, route changes, secure video surfaces, ASR/DST/audio latency, mic Bluetooth recovery, native notifications and actual resource/battery metrics require physical or emulator verification. Controlled host fixtures and framework compilation cannot substitute for them.
- Remote visual model use requires separate authorized configuration and an actual tested capability; the local icon/color/semantic guidance abstains on uncertain/private screens. No hidden screenshots, audio recording, private text retention or protected capture.
- No general ChatGPT subscription entitlement to arbitrary API/vision/voice tools. Official provider connection/account eligibility, external network availability, OAuth and actual response quality need testing with an authorized account. Local deterministic routes do not need a model.
- Third-party communication delivery, real calls, purchases, protected settings, account sign-in/password/OTP, security bypass or payment authorization are not autonomous tasks. Exact review/handoff where supported, no claim of actual transmission without evidence.
- Saved named routes are reviewed app-owned semantic sequences, not silent recording or universal replay. Repair must be demonstrated and verified; arbitrary layout recovery remains bounded.
- Not Play release signing or Play-store policy approval. No production credentials, no Github actions/push/release in this V3 cycle. APK build and signer/package verification must be reported against the new exact SHA, not the previous candidate.

## Continuation acceptance additions

- Run reviewed public Spotify artist/album and Maps place detail goals with
  unseen public names; verify no ambiguous/ad result selection, no navigation
  or media playback claim from detail page, and no coordinate-based action.
- Verify previous-app return after separate explicit and observed launches,
  same-app replay of explicitly verified queries and expiry/private/Stop
  rejection. Manual app switches must not become learned history.
- Try “third visible video” on a supported long list, both indexed and
  narrow declared rows; verify pointer only, clipping and rotation refusal,
  no claim of absolute position.
- Try a local note query using test notes, then Stop, change privacy mode,
  switch app before storage resolves. Verify no unrelated results, spoken
  text, automatic provider use, or note mutation.
- Hold one native review callback, replace the card or rotate/lose focus,
  then deliver it late: the earlier card must not approve new action. Test
  actual app Back/scope, compact mode and pairing with queued skill/scene
  receipts. Controlled host and mounted fixture results remain separate
  from actual Android event/ASR behavior.

### Version 21 focused physical checks

- Start a selected-app reviewed Assist session. Use an unfamiliar public-tab
  phrase with an authorized configured provider. Observe local disclosure
  first, second exact utterance+candidate disclosure, no model send if
  screen/window changes. Confirm the returned nomination cannot tap directly
  and re-observation/action review is separate. Inspect actual allowed app
  layout; no account/token entitlement assumption.
- Interrupt known Maps/Spotify detail or YouTube latest flow before action
  approval. Explicitly request continuation. Verify newly sampled source,
  new review and no replay of an attempted action. Try Stop and revoke
  Accessibility mid-review, re-enable, and verify no stale action or
  continuation automatically resumes.
- Verify public place in Maps, request directions from a second named public
  landmark, review exact origin/destination and Maps disclosure, verify only
  route preview (not navigation). Test stale/ambiguous/loading screen and
  current location/private address refusal; no location permission.
- Test the three-dot Guide in different icon sizes/themes and unrelated
  drag/list grips; no automatic activation. Test orientation, moved UI.
- Stop an app chooser while the dialog closes and before Activity regains
  focus; no stale selected app. Stop an overlay shortcut before focus return;
  no old deferred route consumes a replacement. Check picker/contact expiry
  and lock/background behavior without personal recipients.
