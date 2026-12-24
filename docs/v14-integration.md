# Arrow v14 integration checkpoint

Baseline: `0cf5d3c26d41776e37f78d219f3e4a74448d27a1`, fetched from
`codex/arrow-complete` on 2026-12-23. This branch was clean. Existing
v13 and earlier source archives are unchanged. No changes to main.

## Priority and shared contracts

1. Tap-first Buddy is ready without claiming active speech; the recognizer
   callback, not the overlay state, establishes readiness. Hands-free can be
   enabled explicitly and is bounded. Stop invalidates pending callbacks,
   task work, microphone and narration, without undoing completed actions.
2. Device intents are local, bounded, validated and preferred over
   accessibility interactions. The current app/window is verified before
   claiming arrival; launching an intent does not prove a result.
3. Live inspection is opt-in and scoped. Perception exposes fresh semantic
   targets with uncertainty, rejects protected/stale/ambiguous content and
   does not authorize actions. Cross-app accessibility operations remain
   reviewed, rather than a general unrestricted unattended agent.
4. Provider access is optional for local commands. Third-party screen text
   is data, not instruction. Sensitive/irreversible external operations and
   protected Android screens remain under direct user control.
5. The single native Buddy lifecycle is authoritative; RN Home reports
   actual native state. No duplicate foreground service or UI-only success.
6. Retain exact package ID, profile boundaries, signer configuration,
   lockfile and test suite. Test compiled and on-device behavior separately.

## Ownership
| Specialist | Files / contract |
|---|---|
| 1 Runtime | Wake lifecycle, recognizer state, Buddy/Stop, native start bridge |
| 2 Perception | semantic snapshots, read-only proofs, local visual inference |
| 3 Planning | bounded goal/route validation, postcondition, recovery |
| 4 Voice | local command/follow-up parser, provider/shortcuts |
| 5 UX | Home, visual tutor, drawing/teaching |
| 6 QA | app playbooks, fixture/instrumentation, CI version and regression |
| Coordinator | shared interface, cross-module review, tests, release |

Baseline local 302 app tests and TypeScript passed using identical
locked dependencies preserved from the previous checkout. Fresh npm install
in the cloud failed because the package cache directory was not writable and
downloads needed retries. The source lockfile is unchanged; GitHub Actions
must independently perform the normal frozen install.

Do not infer Android hardware support from fixture/emulator results.
