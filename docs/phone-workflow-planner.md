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
