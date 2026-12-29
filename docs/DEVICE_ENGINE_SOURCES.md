# Device Engine reference provenance
Conceptual study only; no upstream source copied. Original Arrow source retains its existing provenance and notices.

| Repository / exact SHA | License | Actual source examined and disposition |
|---|---|---|
| [OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse) `db3a107556b8fbf3dc346f7b54e5fce3e36dad07` | MIT © 2026 joungminsung | AccessibilityTreeReader, PhoneUseAccessibilityService, ToolExecutor, ContactsTool, native observation refresh and executor tests. Adapted design concepts only: bounded selected-window tree; fresh re-resolution; explicit native review. No code copied. |
| [closepaw](https://github.com/imoonkey/closepaw) `75dae2653f5a6b25d5df51ee7008b0f830de1536` | Apache-2.0, NOTICE © 2026 ClosePaw Authors | AndroidPlatform.kt, AccessibilityPlatform.kt; distinct capture/dispatch, launcher resolution and blocked surfaces. No code copied. |
| [Freedive](https://github.com/LarryWg/freedive) `cb670de257fc8ce84e62dd7118159d6c2af85426` | MIT © 2026 Larry Wang | src/control/kotlin/dev/freedive/AgentScreen.kt, AgentGesture.kt, ScreenRecognition.kt and AgentDeviceTest; IDs scoped to visible items, ambiguous labels reject, semantic result proof rather than a launcher link. No new upstream code copied; previous Arrow provenance unchanged. |
| [TryWani](https://github.com/TryWani/trywani) `869954415fd3d31db2bab8026edc5b2ef8bde6b2` | MIT © 2026 Wani contributors, third-party notices | app/src/main/java/ai/updraft/app/agent/ScreenReader.kt, Contacts.kt: semantic tree and name disambiguation. We intentionally use OS single-contact selection rather than broad READ_CONTACTS. No code copied. |
| [android-agent](https://github.com/Fox-Islam/android-agent) `178423903409b8310eeb2d8017526a3b74f363a5` | No LICENSE found at revision; do not copy | app/src/main/java/com/foxislam/androidagent/agent/ToolPipeline.kt, Approvals.kt conceptual centralized gates. Do not reuse its arbitrary gesture or broad automation. |
| [MobileAgent-Android](https://github.com/GiggleWang/MobileAgent-Android) `31e3662d4bec9d8101997a2bd6f63a2c6d04e153` | MIT © 2026 Yixiao Wang | app/src/main/java/com/mobileagent/app/agent/Executor.kt and ActionReflector.kt: separate execution from reflection. Brain owns model reasoning. No code copied. |
| [handy-ai](https://github.com/fainir/handy-ai) `99838f019dea32cc055ec729c4c2f5ee5a803873` | MIT © 2026 Nir Feinstein | app/src/main/java/com/claudeagent/phone/AgentAccessibilityService.kt, ScreenOcr.kt, AgentActions.kt: callback-scoped capture, lifecycle and cancellation. No general screenshot or blind gesture routine copied. |

See individual workstream docs for limitations and upstream-specific details. No extra licenses or dependencies were imported.
