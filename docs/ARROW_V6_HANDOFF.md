# V6 phone planning with your own API key

Base commit `4106eb2` on `integration/brain-v5-complete`. Local branch
`integration/arrow-v6-universal-brain`. This checkpoint covers reviewed
phone navigation, including Buddy nominations and reviewed search drafts.

## Android setup

1. Start as a guest. Open Settings → Connections and permissions → Use an API key for phone navigation. If ChatGPT navigation is active, turn that off first.
2. Pick OpenAI, Gemini, Anthropic, Groq, OpenRouter, DeepSeek or Custom HTTPS. Use the exact ID of a text model available to your account. It must support the selected chat protocol and return a small JSON object. For a custom server use a trusted lowercase HTTPS origin, e.g. `https://planner.example`. Arrow appends `/v1/chat/completions`. Use a dedicated key for that host.
3. Enter the key in the native Android dialog. Optionally save the profile encrypted on this device. Enabling a provider sends no request. To check it, select Manage navigation key → Send test request. This sends a synthetic Photos choice and may incur a provider charge.
4. Choose a test app in selected-app discovery. Review the proposed disclosure and use AI navigation in the overlay. Confirm the intended provider appears at every network review. Check the actual destination before approving a tap.
5. Turn off API navigation to cancel pending provider calls. Forget saved key and disable removes the one saved profile and its Android Keystore key. A session-only key does not overwrite a previously saved profile. A saved key needs explicit reactivation after the app process restarts.

The API setting only applies to phone planning. It does not replace credentials for realtime audio, drawing, teaching, a configured relay or the ChatGPT account. The local on-device routes continue to work without a network provider.

## Implementation

- Native ApiSetup keeps key entry and encrypted storage outside JavaScript. One optional AES-GCM profile in Android no-backup storage binds the provider, model, origin and secret. The password field excludes autofill and the dialog uses FLAG_SECURE.
- AgentApi implements Anthropic Messages and OpenAI-compatible text requests. PlanningHttp rejects redirects. The existing planner checks strict response envelopes, validates nominations against the observed options and rechecks native action policy. No model output is executable code.
- The per-goal request budget remains in force. Disabling or replacing a key invalidates earlier selections. A user must review a new provider. No silent provider fallback.
- The connection test has no user or device content. Real planning requests can include the reviewed utterance and public options. Read the preview. Provider charges and retention policies vary.

## Next checks

Run both CI test scripts with a report directory. AgentApiTest uses a process-local simulated HTTPS handler. The Settings render test uses a simulated native module. Run the release linkage audit on a real release AAR as well.

On a device verify Android Keystore persistence, key deletion, rotation, Stop during network activity, expiry, revoked keys, and consent on every provider switch. Test live API access only with explicit authorization. Validate model compatibility individually. No real key should appear in logs, test files, backups or exports.

Remaining V6 work includes per-provider usage and spending controls, model discovery, local inference for the planner, multimodal routes, continuous voice, cross-app plan recovery and physical acceptance. The original V23 selected-app and action review boundaries still apply.

## Selected-app recovery

A stale screen or missing control rejected before dispatch can lead to one
fresh decision for the same screen, tool and caption. Every proposal needs
a new observation, action ID and review. The destination adapter allows four
proposals, at most three inputs, five planning observations and one scroll
proposal. A rejection does not count as entering a menu. An uncertain
dispatch ends the turn. A confirmed action still needs independent evidence.

For a manual check in a non-sensitive test app, start navigation to a public
destination behind two menus. Change the layout before the first approval.
Check that an obsolete review cannot tap anything, then approve only fresh
proposals. Repeat with Stop during recovery and confirm no subsequent input.
Try “Show me Photos instead of Gallery” and verify that only Photos can be
the destination. A preference cannot make an unknown destination eligible.

The local synthetic navigation comparison moved from 46 to 48 verified
goals out of 54 after adding preference phrasing. The six unresolved goals
use unfamiliar names. This corpus informed the changes and is regression
evidence only. The separate multilingual cohort stayed at 36/36.

## Voice navigation and installed app sequences

Use on-device speech, regular mode and Phone Agent verification. In Buddy, say
“Open Clock then launch Calendar” using two or three distinct installed
launcher names. Check the expanded names and package IDs before tapping the
single plan review. No provider or saved app mapping is required for this path.
Existing supported search sequences retain their own verification rules.

Each launch is re-resolved against the reviewed component, UID and update time.
The next launch requires stable foreground observations at least 300 ms apart
and a final check of the previous window. Missing proof stops the run after
four seconds per launch. The whole execution expires after 20 seconds. Stop
cancels remaining work. It cannot reverse an earlier Android launch. Success
only establishes that those apps reached the foreground. The sequence grants
no permission to copy data or operate controls inside them.

For a selected app with an active Assist session, try “Take me to the Field
Notes section” or “mujhe Trips section dikhao”. Review local inspection,
then the exact tab. A native TabWidget may supply the name via one contained
static TextView. Compose still requires direct semantics. Ambiguous captions
and unrelated page text cannot nominate a tab.

Ask Guide “Where is the search icon?” on a non-sensitive test screen. It can
recognize an app-owned semantic resource ID on a button or its single inert
image child. A hint is read-only. Check duplicate icons, conflicting IDs,
moving layouts, missing labels, Stop during lookup, switching apps during
verification and an unavailable second launcher on a real device.

### Continue to a tab after launching

With on-device speech and verification enabled, say “Open Reader and select
the Library tab” or “Atlas kholo phir Trips tab dikhao”. Substitute actual
launcher and tab names. One to three named app launches can end with one
tab in the final app. Only a non-system final app eligible for local inspection
is supported. Android 13 or later is needed for foreground checks.

The first card lists the apps and requests local inspection of the final tab.
The second card confirms the exact tab action. A tab that is already selected
requires two consistent samples and no tap. For a new selection, the native
policy consumes one fresh approval and verifies the selected state twice.
A changed window, ambiguous name, missing tab, Stop, or stale review ends the
attempt. This path does not scroll to hidden tabs, submit searches, or tap
generic buttons. It never sends a screen to a provider.

On-device checks still needed include a slow launch, a duplicate app name,
replacing the active app between cards, Stop during verification, already
selected tabs, and both Android TabWidget and Compose tab strips.

### Search or type in an unfamiliar app

Use on-device speech in regular Buddy mode with Phone Agent verification on
Android 13 or later. Try these commands with the exact name of an installed,
non-system app. Existing app-specific routes still have priority.

- “Open Atlas and search for Red Pandas”
- “Search Atlas for Blue Lake”
- “Atlas mein Mumbai search karo”
- “Type Red Pandas in the search box” while the app is in front

Review the package, app and exact query. A search can send the query to the
destination app and its services. If the app exposes one eligible Android
ACTION_SEARCH handler, Buddy rechecks the installation and handler before
sending an explicit intent. Reporting visible results requires the query in
the app-owned search field and matching text in a labelled, indexed results
list on two stable observations. A sent but unverified intent is never retried.

Typing requests skip that intent. Apps without a unique search handler use
the same local typing path. An optional reviewed tap opens a visible Search
control. Buddy requires a unique, accessible, empty search editor and a new
approval before typing. Two fresh local comparisons verify the exact text.
The app may search as you type. Submit manually if needed. No global Enter,
clipboard paste, replacement of existing text, or typing into other fields.

Device checks still needed include microphone routing, changing apps before
approval, Stop during each review, duplicate editors, keyboard opening,
live filtering and an app that handles ACTION_SEARCH without displaying a
verifiable results list. The host tests simulate native callbacks.
