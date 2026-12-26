# V4 regression evidence

Frozen baseline 852e088 (source-equivalent to authoritative 96fb005) independently rerun on authorized cloud:
- Application named checks: 483 pass, 0 fail.
- Packaging: 95 tests OK.
- Relay: 30 tests OK.
- Total named baseline: 608 passed. This is not a final V4 result.
- Coordinator after realtime audio route-monitor change: existing wake invariant suite passed, including host topology and stale-turn checks. Android callback execution still unverified.
- Build preflight passed; exact V4 APK assembly pending integration. No real emulator or physical-device run claimed.

Independent held-out evaluation, exact merged source regression and package proof will be added when available.

## Coordinator voice reliability follow-up
- Actual packaged JavaScript now rejects delayed response creation IDs after barge-in/manual interruption, waits for a fresh VAD turn after manual interruption, starts muted until matching output and retires duplicate response IDs. Node VM controlled transport tests: **7/7 pass**, including late response creation, duplicate IDs, stale captions, Stop while media acquisition is pending and audio-only policy acknowledgment. These are protocol/event simulation, not actual acoustic measurements.
- Optional Chromium loopback attempted on both V4 and unchanged V3: blocked by missing chromium executable payload (/usr/lib/chromium/chromium), not a demonstrated WebRTC regression. No browser download or personal session used.

## First integrated compile diagnosis
Frozen c69efe8 host TypeScript and 488 application, 95 packaging, 30 relay checks passed (613 named checks at provisional checkpoint). Kotlin SDK37 compile passed; actual Java compile identified an incompatible merged call to WakeBuddy.offerVoiceNavigation missing the original utterance argument. Root fixed both signature paths by supplying wordsHeard at 5f844e4. The 2cead93 package attempt was stopped at dependency installation once this definite source error was discovered. It produced **no APK**; the previous APK is not a V4 result. Exact integrated source must compile and be packaged after the remaining core changes.

## Integration repairs and focused retests
- All complete Java sources at 5f844e4 compiled independently against SDK37/real Expo and frozen compatible Kotlin outputs, exit 0 (not yet complete current Gradle release).
- Combined mounted Buddy skills initially failed on a cumulative claim count after independently added approved video-example flow. The integration correction d618965 captures the exact pre-match claim count, preserves the assertions of zero new documents before the next separate review and exactly one afterward, and preserves the independent prior video-example increment. Rerun Buddy skills and Universal planner components both passed with controlled native/provider fixtures. No weakened approval or product logic.
- Agent 6 V4 intermediate held-out re-evaluation 69ae7ee exit 0: 42/54 positive goals verified, 66 safe negative noncompletions, zero wrong-target inputs; see GENERALIZATION.md. First focused compile attempt had a missing production class source-list dependency; the harness was rerun with the real observation classes (no stubs).
