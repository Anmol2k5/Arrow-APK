# Agent 1: Central Brain, verified navigation and learned workflows

**Base:** ce354f90ee6c2a5af97c95eb9b797e4c9c1cf976, same integrated tree as requested e89cca8. Work is local on local/v2-central-brain. No cloud provider, personal app, personal device or GitHub operation was used for these checks.

| Capability | Actual production entry point / behavior | Boundary |
|---|---|---|
| Fast local reasoning | In a visible selected-app Assist discovery session, choose **Find a control on this phone**, or request a supported public destination by voice. A direct control or sole reversible menu is proposed without a model request. | Nine public destination concepts (including Search). Native review for every tap, plus post-action evidence and two independent destination observations. Not arbitrary phone operation. |
| Ambiguity and recovery | With two or three distinct, nonoverlapping observed menu/browse controls, Ask which route to try. Bind that exact choice to package, session, window, rotation, bounds, fingerprint and alternatives; then re-observe and require separate action approval. | No coordinates replayed, no duplicate-label guessing, no automatic fallback after unverified input. Menu only succeeds if that destination is actually revealed. |
| Outcome sequencing | Tap to compose 2–4 public tab destinations or say “Open Albums then Library” / “एल्बम खोलो फिर लाइब्रेरी खोलो”. Each leg plans against the *current* screen; a verified result is required to advance. | One selected app, 90 seconds for entire itinerary, closed set of eight non-sensitive tabs, no new desktop or network requirement. No claim of unrestricted multi-app autonomy. |
| Working memory and corrections | Typed in-memory task, scope, next leg, completed count, native tool/action/receipt, previous destinations and expiring review. Before starting, change a numbered/last destination by touch or voice; e.g. “नहीं, दूसरा संगीत करो”. A new preview is required; old callback is spent. | Never silently changes a saved workflow or completed action. No restoration of pending actions after restart. |
| User demonstration | Separately enable public tab learning for one supported package, start Teach a tab workflow, manually select each tab and press Record. Two independent observations must agree on a newly selected tab before recording. After 2–6 steps, review and save. A named tab order can be invoked through Buddy or used as an editable draft. | Only closed tab tokens plus chosen nickname persist locally, not coordinates, text, screenshots, personal app contents or audio. Editing original shortcut name/deletion remains explicit. Does not learn arbitrary gestures or form filling. |
| Context transfer | “Ab same Spotify pe search karo”, “same cheez Spotify par search karo” and “previous app par wapas jao” resolve against the expiring verified search and real source window. User sees destination and exact search terms before approving. | Return-to-app does not replay a search. Only fresh verified YouTube, Spotify or Maps query memory supplies a source. No third-party search proof claimed by host tests. |
| Provider and proof | Registered account bound by identity. Three remote attempts maximum per native navigation goal; distinct diagnostics for login, denial, rate limit, timeout, connectivity, bad response, budget and server problems. Only untouched goals can offer fresh local fallback. Tool reports include actual case-specific postcondition, task and action IDs, status and safe next decision. | No silent provider changes or retries. Only closed evidence enums enter a consented provider prompt. No raw IDs/errors/tokens sent. No live account tested. |

## Verification evidence

- Ran production JVM AgentBrainTest, DeviceBrainTest, NavigationJourneyTest and TabDemonstrationTest (Kotlin 2.2/JVM 17). Coverage includes real projection, policy stage/approve/consume, verifier, independent destination proof, ambiguous controls, layout changes, cancellation, no-op completion, different window/session, duplicate callback, unsafe/expired/overlapping demonstration and false success boolean.
- PhonePlanningConsentTest passed against actual registration, budget, HTTP/timeout/error mapping and account replacement/revocation. No external requests. BuddyPipelineTest passed including the new Hinglish transfer and return.
- Ran mobile TypeScript check and node --test tests/phone-agent*.test.mjs: 12 passed, 0 failed at the workflow milestone. Full integrated regression and APK are owned by the release coordinator.
- Android SDK 37: production Kotlin service, planner, consent, lesson and store sources compiled against the local SDK and prior release module ABI. Changed WakeBuddy.java compiled with JDK 17. Not a claim that the phone UI ran.
- Added CatalogCheck.DEMONSTRATED_TAB_JOURNEY plus separate, offline TabPracticeActivity. Compiled instrumentation source and both Java fixture activities; built and signature-verified the **QA fixture APK**, SHA-256 adfcd6abe30ee92cf913152509d02bf743ef53269e6cadfdefa0754d4672bff4. Scope: actual framework views in test code, synthetic human, no model. It was not executed by this specialist; this fixture is not the product APK.

## Remaining real-device checks

1. In the final integrated Overlay release, verify tap-to-talk with local ASR in an expressly started local Assist session; give a compound public-tab goal and an unstarted correction. Local-ASR source guard belongs to Agent 4.
2. Verify service focus/keyboard, native review cards, Stop and permission revocation on OxygenOS 14; reorient or switch windows midway and verify that no later legs execute.
3. Demonstrate two distinct tabs on an actual third-party version that exposes selected states; save, name, recall, then disable the learning grant and verify it refuses replay. Distinct custom-drawn/hidden/dynamic targets should abstain.
4. Optional separately opted-in provider: verify actual account eligibility, model choice, cancellation and failure messages. A provider registration screen or host test does not establish live authorization.
5. Open non-sensitive tab menu alternatives, choose one, change it before review and check stale rejection; verify that dispatch without the intended effect cannot complete a task.

## Local implementation checkpoints

- b2fbc3e151594b827a7a3607b85cd887cf0fbd69 Plan reviewed public control navigation on-device without a model account
- 8bc935d4a04070b5fb139546da2a147bda07ffbd Learn a user-demonstrated tab workflow from checked local observations
- 00deb90bd6a8a29758461618d876f2d505da5bdd Link bounded multilingual workflows and named tab replay to verified device navigation
- ea11b1361492d987a4a971084b558c8db2d0aab9 Bound consented provider requests and distinguish local recovery from external failures
- 802e135fdadad3c56b1b80c12cd1d31b9d84eb83 Bind spoken and touch corrections to an unstarted workflow and require a fresh review
- 37caa79304c8445de505caf40d6aca76d007ad69 Resolve mixed Hindi cross-app follow-ups against verified search context
- 1e2c526d68a7a8c43f3c7fdacb760f5134f6251e Require effect-specific native evidence and expose a bounded tool receipt
- 8d92389a30f078dc09d6d37eabd19ebf80ccbf30 Exercise learned tab journeys against a separate real Android tab activity
- b8c4b6a82395ccbf9776c693f07a7e0c76cbde4b Resolve competing local menus through a fresh, user-selected route
