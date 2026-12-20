# Phone workflow planner
On **This Phone → Home → Plan a phone workflow**, enter one goal and an HTTPS relay address/token. Choose the provider explicitly. **Review planner request** shows the exact prompt sent with that provider selection. Only **Send reviewed planner request** makes the request. The relay receives the inspected prompt via its chat contract and the relay credential as an authorization header. There is no fallback, background planning, screen or app inventory, history or microphone access.

The provider proposes 1–6 steps. Supported destinations include the photo and video viewfinders, Settings, Bluetooth, Wi-Fi, Display, Battery Saver, Calculator, YouTube and an app you choose. A YouTube search shows the proposed words and verifies that the native preview matches them. Other steps cover local arithmetic, a manual note and an optional pairing-control check. Arbitrary package names, URLs, gestures and requests to post, send, purchase or write settings are not commands. A result outside the registry is rejected. A note does not make Arrow take any external action.

A chosen-app step starts with **Choose an app for this step**. Picking returns only the selected local identity, never the device inventory, and does not open the app. The provider cannot specify or preselect an app.

Each Android launch step needs **Preview Android step** and a separate **Approve and open this step** tap. Arrow resolves the destination on this device and binds the displayed name/package to a one-time launch approval. A changed, canceled, stale or lost-focus preview cannot start any step. When Android accepts a handoff, the plan waits for the user to return and choose **I saw the expected screen** or stop. This is user-confirmed observation, not Arrow reading another app. The next step never opens automatically. Use **Stop workflow** to discard the remaining plan; it will not close an app you already opened.

The plan is in memory while Home remains mounted. It is not persisted or resumed after closing the screen, process death or rotation that destroys the view. Changing focus cancels pending provider requests and Android reviews; an already accepted handoff can retain its waiting state for the user's return. Phone lock or switching apps runs nothing.

Validation: `cd mobile && npm run typecheck && node --test tests/phone-workflow.test.mjs`. Tests distinguish an actual local HTTPS NDJSON relay request from a real-device run; the test relay does not call a paid model. Physical Android handoff and real provider planning quality require device/model testing.

## Verifying the pairing control

Use **Try offline Bluetooth check** for a local run without a relay. On Android 13 or newer, enable the optional Bluetooth inspector first. Select **Approve one Bluetooth inspection**, then return from system Settings and tap **Check inspected screen**. The inspector has ten seconds to find a supported screen and retains the sanitized result for up to one minute.

A matching one-use observation must contain one enabled “Pair new device” control. Arrow reports its screen region. Missing, ambiguous and expired results stop the step. A successful check confirms only the presence of the control. It leaves Bluetooth and device pairing unchanged. No inspection result goes to the planner.

## Guided changes with Android verification

Open **This Phone → Home → Open phone commands** and type or dictate “turn on battery saver”, “बैटरी सेवर बंद करो”, “screen timeout 2 minutes” or “स्क्रीन टाइमआउट ३० सेकंड करो”. Preview the command. For a two-step run without an AI provider, use **Open phone workflow planner → Try offline battery plan**. It checks for a 30-second timeout followed by Battery Saver on.

1. Tap **Check current setting**. Arrow reads only this value on your phone. A match allows you to continue immediately.
2. If the value differs, use **Preview Settings page** and review the destination. **Open and verify on return** opens the system page. Make your own selection there. Some phones restrict Battery Saver while charging or limit the available timeouts.
3. Return to Arrow within two minutes for one automatic check. You can also choose **Check setting again**. If Android supplies no usable reading or the value differs, the step remains incomplete. The reported timeout is the configured value. Device policies may affect when the screen actually turns off.
4. Select **Continue after verified check** to advance. Stopping discards the plan and any pending return check. It cannot reverse changes you made in Android Settings.

The planner can propose a boolean `battery_saver` goal or a `screen_timeout` of 15, 30, 60, 120, 300, 600 or 1800 seconds. The provider never supplies verification results or receives device readings. No settings-write permission is required.
