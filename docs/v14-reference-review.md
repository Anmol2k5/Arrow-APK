# v14 reference review

Pinned public source review on 2026-12-23. Existing adapted Freedive
notices in THIRD_PARTY_NOTICES.md remain applicable. These additional
files were inspected as design references; no code was copied from them
by the coordinator.

| Project / revision | License | Source inspected and decision |
|---|---|---|
| LarryWg/freedive / cb670de257fc8ce84e62dd7118159d6c2af85426 | MIT | `src/assistant/kotlin/dev/freedive/CommandPill.kt`: explicit voice/text entry, private input and unobscured touches. Keep v13 adapted guide labels/ink; separate tap-to-talk and idle state. |
| droidrun/mobilerun-portal / 180b77ec3db5a808963d047b37cd6abec52d7ee8 | AGPL-3.0-or-later (actual LICENSE) | `AccessibilityScreenshotApi30.kt` uses supported screenshot API and closes the buffer; reference architecture only, no copying, no unreviewed screenshot transfer. |
| prasanthsasikumar/openclicky / 3893bf7d2945db48fda401b67bd0a2b3c788d5ea | MIT | `agent/src/realtime.ts` separates voice I/O, interruption and work handoff. Desktop ffmpeg paths and subprocess agent are not Android substitutes. |
| fundotinc/joyride / a4afc71f01ec98d5f09ac5f3c7927a62e9ee77b6 | MIT | `kernel/service/src/inc/fun/joyride/skydive/CursorIdle.kt`: continuous idle animation phase with eased transition around movement; no mandatory remote session or platform-specific runtime copied. |
| JosssphZhou/poki / 977f7497cb2b6a4e01dcf1029bdb5d1bdb099131 | AGPL-3.0 | `desktop/app/src/screens/Setup.tsx`: explicit setup steps with clear errors; iOS signing/device pairing is not appropriate on Android. UX reference only. |
| TryWani/trywani / 869954415fd3d31db2bab8026edc5b2ef8bde6b2 | MIT | `app/src/main/java/ai/updraft/app/agent/Planner.kt`: separates high-level planning from lightweight steps, bounded wait and optional plan; model proposals cannot authorize native actions. |
| adityapeela/heytappy / c94c1f384756d7165164a498993deafe499bfbd3 | No license identified | `app/src/main/java/com/agentchat/guide/GuideCanvasView.kt`: visual annotations, non-touchable guide, coordinate space. Independent original implementation only. |
| JuanQuenga/skydive-ios / 10456012c84261a648005dc594c07bde4c5a5370 | Apache-2.0 | `Runtime/Sources/PhoneProbeCore/ExtendedAgentProgress.swift`: differentiates image/decision progress from actual runner completion. Preserve this distinction; do not port iOS runtime. |
| Bndrwe/bob / fa751c580499ac53bb37fe0824a94208cdcaca1f | MIT | `kernel/README.md`: explicit geometry bounds/closed mesh contracts; 3D kernel not Android phone control; retain validated editable 2D scenes rather than importing it. |
| erumkatzwan/agentic-product-starter / 60b05d06374b07e32b19bda5b3bad92c170b2948 | MIT | `README.md` and repository tree identify quality gates, SDKs, multi-platform project structure. Use CI discipline, not a rewrite onto its stack. |

A license permits only the rights stated in it; separate assets and
dependencies may have other terms. Existing Arrow license and notices
are preserved, and adapted source must retain its individual attribution.
