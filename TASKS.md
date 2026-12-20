# Expanded Arrow Android acceptance tracker

Continues public checkpoint `68d3b7d` (tree `16d92390a99df19ad318de51b6ef291f9765467d`), not the older Lab APK. Build evidence for that checkpoint: [GitHub Actions](https://github.com/Anmol2k5/Arrow-APK/actions/runs/50465388755). Pending rows below are not claims of functionality.

| ID | Owner | Depends on | Acceptance evidence | Working status |
| --- | --- | --- | --- | --- |
| A2-DEV-01 | Device | Baseline native bridge | Separate, controlled fixture: dynamically positioned controls, one fresh reviewed grant per action, changed-screen evidence and stop. A wrong package/signer must fail closed. | Local implementation integrated; full CI pending |
| A2-ORCH-01 | Orchestration | DEV-01 for fixture flow | Streaming model proposals treated as untrusted; local task tracks approval, stale observations, repeated actions and measured outcome. | Local implementation integrated; full CI pending |
| A2-UI-01 | Product | Baseline shell | New Home surfaces only local content and opens editable drafts; verify fixed deep-link navigation and saved floating placement. | Local implementation integrated; full CI pending |
| A2-DATA-01 | Intelligence | Local platform secure store | Reviewed memory add/edit/search/delete; structured skills may produce only previewed tasks/drafts; no implicit relay context. | Local implementation integrated; full CI pending |
| A2-VOICE-01 | Multimodal | Guide crop gate | User starts camera and reviews image before use; photos cannot serve as fresh screen-verification evidence. Existing foreground voice remains scoped. | Local implementation integrated; full CI pending |
| A2-QA-01 | QA | DEV-01 and joined changes | Keep base/nano manifests and native verification, add isolated emulator coverage, run all suites, flag what could not run. | Local implementation integrated; full CI pending |
| A2-PC-01 | Root | Existing paired protocol | Foreground generations expire pending PC operations and previews. No automatic replay of an interrupted click; remote outcome may remain unknown. | Local regression tests passed |
| A2-ARCH-01 | Root | Existing archive | Exact text preview and explicit OS share action for one selected snapshot; excludes summaries, archive metadata and detectable credentials. | Local regression tests passed |

## Scope and evidence rules

- No Windows access, force push, default-branch mutation, Releases, secrets or interim APK delivery.
- Use only explicit foreground participation. Screen and model outputs are never permissions. Re-use Android consent prompts rather than emulating them.
- The separate controlled fixture must not enable targeting arbitrary apps, injection into private accounts, or permission bypass. Real-device behavior, official store compliance, live providers and realtime voice are independent of compilation.
- References may inform architecture; don't import incompatible AGPL code, identities or nonofficial provider session mechanisms.
- Restore the newest verified source after a reset; preserve original tests, base/Nano split and package/signing identity. See [RESUME.md](RESUME.md).
