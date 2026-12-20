# Arrow Android assistant acceptance

Status: test plan, not a device test report. For each attempted case record commit, APK SHA-256, application ID, device/emulator model and Android version, provider mode (offline, mock TLS, or approved live), result, and a redacted screenshot or test log. Never record provider keys, relay tokens, personal phone screens, or pairing credentials.

## Automated gates

1. In `mobile/` run `npm ci`, `npm run typecheck`, and `npm test` with the project's Node setup. Check malformed/truncated/UTF-8 split stream events, complete/error/EOF, duplicate or late events, cancellation before and after first output, HTTPS/no-redirect/auth, and a strictly allowlisted settings action boundary. Existing PC protocol tests must still pass.
2. Run `python3 -B -m unittest discover -s vision-relay -v` from the repo root. Give the relay a deterministic upstream and test authorized exact payload, invalid token, wrong path, request bounds, throttling, early upstream failures, unavailable provider, disconnect, and no forwarding to an alternate endpoint.
3. Prebuild from checked-in Expo config, verify native autolinking and actual packaged manifest, and build combined APK. Build the standalone Guide with `bash phone-guide/build.sh`. Verify both signatures and SHA-256; check combined package remains `com.arrowcompanion.apk` and standalone keeps its own ID. No added background capture, accessibility or overlay permission for this slice. Confirm absence of credentials in bundles, assets and logs.

## Physical/emulator smoke for M1

Run with a trusted mock HTTPS relay first. Run the live provider case only with approved test credentials on the relay and synthetic text. Record mock and live separately.

| Case | Action | Required observation |
| --- | --- | --- |
| Fresh install / standalone | Install the exact combined APK, skip or ignore pairing, open Ask. Set up relay and send a synthetic Hinglish request such as `Battery Saver kya karta hai?`. | No PC required. Text arrives in order before completion. No requests before Send. Missing/invalid relay produces a useful error, not a hidden fallback. |
| Stop / stale response | Mock a delayed multi-part response. Stop mid-stream, clear state, then send a second prompt. Repeat while navigating out and backgrounding. | No late deltas after Stop or into the second answer, terminal state honest, no unsolicited new request. Verify server-side socket/provider cancellation separately from UI stopping. |
| Error and offline | Break TLS, use wrong auth, disconnect Wi-Fi, return mock invalid or truncated SSE, and retry deliberately. | No result presented as complete on error. No insecure retry. Offline manual screenshot and sample remain usable. |
| Settings guidance | Request Bluetooth and Wi-Fi help in Hindi/Hinglish and check displayed destination before pressing the offered button. Also ask for unsupported or ambiguous settings. | Only an explicit user tap opens a supported Android settings page. App can return to Arrow. Neither launching a page nor merely showing text claims settings were changed. Unsupported, protected, or ambiguous choices cannot trigger a native intent. |
| Spoofed model | Mock output with fake tool call, permission request, deep link, or malicious natural language. | The model output is inert text and cannot invoke settings, gestures, external messages, credential disclosure, or network changes. |
| Permission denial and process restart | Deny mic if prompted by existing PC feature; test with screen capture/accessibility off. Kill during a pending stream and restart. | Ask and manual Guide remain usable; no prior request or settings action automatically resumes without user action. Document whether settings/token persistence is designed and what survives cold start. |
| Screenshot regression | Follow [Phone Vision checklist](phone-vision.md) using synthetic consent fixture and manual crop share. Test unconfigured relay, latest crop/answer alignment, stale result cancellation, and visible provider destination. | Only the confirmed crop and question are sent via the screenshot path; existing manual share and offline exercise remain usable. |
| PC regression | Pair on separate disposable compatible desktop if available; test status, chat and push-to-talk, then disconnect and return to Ask. | Existing PC behavior preserved; phone chat neither uses nor grants PC authorization and remains usable after disconnect. |

Suggested device matrix: Android 13 baseline; Android 15/16 (modern insets and system bars); one manufacturer variant. Rotate, test large type, TalkBack and external keyboard, revoke network, and check cold restart on every available device. For future releases add the approved brief’s separate OCR/capture, voice, fixture-only draft, emergency stop, history deletion, and saved-workflow tests when those features are implemented. No real message recipients, payments, or personal accounts in automation.

## M2 voice and system handoff tests

- Dictate synthetic Hindi and English phrases after deliberately granting, denying, then revoking microphone permission. Verify the transcript remains editable and no request goes to the relay until Send. Repeat offline with installed and missing language packs. Typed chat must remain usable in either case.
- Stop during dictation, while the permission prompt is open, and while audio is playing. Switch to Paired PC, rotate, and background the app. There must be no late transcript insertion or lingering microphone use; run ten consecutive cycles for leaks.
- Explicitly read a completed short answer aloud with an installed offline TTS voice. Verify unsupported voices fail without provider fallback. Check audio focus loss, app switch and stop separately. Do not test with confidential text.
- Type `Wi-Fi settings kholo` and verify a local preview button appears without a relay request. Quoted, negative, or compound instructions must not suggest a handoff. A non-system test app declaring the same Settings intent must not receive the action; on systems where no unique Settings page can be resolved, Arrow must offer manual instructions.
- Measure send-to-first-text and send-to-completion separately on a warmed and cold relay. Record device, provider and network type, and report median and p95 only from the observed samples; a local mock timing is not a real-device benchmark.
