# This Phone · screenshot-to-answer beta

Phone Guide is separate from **Paired PC**. It does not use the desktop connection or its credentials. Pick or share a screenshot into Arrow, tap the control, and type a question. **Analyze in Arrow** prepares a crop on the phone; review that exact crop, the question, and the relay destination. Nothing is sent until you choose **Send crop to relay**. Arrow displays the answer and, when available, highlights a target inside the reviewed crop. You still make every tap yourself.

Without a relay, the offline sample and **Share crop…** work as before. Sharing to another app is a separate action; that app may keep what you share and its answers do not return to Arrow.

## Private relay setup

Run the included server in [`vision-relay/`](../vision-relay/). With `OPENAI_API_KEY` and `ARROW_RELAY_TOKEN` injected by the host’s secret store, start it with `cd vision-relay && python3 relay.py`. It listens on `127.0.0.1:8787` by default. Forward only `POST /v1/guide` through your HTTPS proxy and enter the complete URL (for example, `https://relay.example.com/v1/guide`) in Arrow. Use a trusted host and TLS certificate. Keep the provider API key on the server, never in the APK, chat, or Phone Guide. Generate a separate high-entropy access token for the relay and configure its public HTTPS URL and token in **Vision settings**. Do not reuse the token for your desktop connection. Keep the server behind a trusted HTTPS reverse proxy; never expose its loopback service directly to the internet. Do not log request bodies or authorization headers. Set provider spending limits before enabling the live provider.

The relay and its configured AI provider receive the approved crop and question. Other parts of the screenshot are excluded. Use a synthetic or non-sensitive screenshot for first tests and check the hosting and provider retention terms before sending private content. **Cancel analysis**, switching away, or **End / clear** stops local work and hides stale results; it cannot undo data the relay received. Phone Guide does not keep the token between activity sessions.

## Acceptance checklist

Use a synthetic screenshot and a private mock relay that records request counts, approved crop bytes, and no real credentials. A cloud compile or APK signature alone is not a device test.

| Test | Pass condition |
| --- | --- |
| Cold and warm import | Picker and Android Sharesheet show one screenshot; previous results clear on replacement. |
| Region and exact preview | Center and edge taps crop correctly. A tap in the letterbox does not select. Decode the received PNG and compare its size and pixels to the approved preview; outside-crop fixture markers are absent. |
| Send consent | Pick, tap, type, open review, then cancel: zero relay requests. Reopen and send: exactly one request with only the shown crop and question. |
| In-app answer | Mock a bounded target near an edge; highlight aligns with the reviewed crop, not the full screenshot. With no target the text answer still appears. |
| Recovery | A failed request leaves manual share available. Cancel a slow request or replace the screenshot; neither late success nor late error appears. Change the question or relay settings and repeat. |
| Separation | Install combined APK, use This Phone without pairing, then check pairing/text entry separately and confirm they were not modified by a Phone Guide request. |
| No relay or airplane mode | Offline lesson remains usable. Unconfigured analysis does not attempt a request. Manual share still shows its own review and chooser. |
| Sensitive surfaces | Check rotation, large text, keyboard navigation, and secure previews on physical Android 13+; verify no media is logged or silently uploaded. |

Before public rollout, validate real-device install and UI on at least two Android variants; verify the combined APK, actual relay authentication and provider response on synthetic data; review consent/privacy disclosures and official release signing. This feature does not add screen capture, accessibility control, or autonomous actions.
