# Agent 4 — native Android execution and recovery

**Scope:** a selected public application, an active visible Assist session and a human-reviewed action. No unrestricted cross-app automation, background screen capture, coordinates or new manifest permission. Verification describes onscreen effects, not what a third-party server did.

### What changed in production

- A spoken vertical scroll is grounded to the one eligible scroll container or to the innermost eligible native input-focus owner. For 2–4 explicitly identifiable native panes without an unambiguous focus owner, ask which pane. The choice lists the safe Android resource name and relative position; it is single-use for 8 seconds, revalidates the session, window, display and blinded layout, then opens a **separate** exact-action review. A generic duplicate “Scroll” remains withheld from the unscoped resolver.
- Find-until-visible validates its requested public destination in the reviewed pane. Moving an unrelated sidebar does not count. Per-pane verification uses uniquely distinguishable public row witnesses. Horizontal, unidentified, obscured and ambiguously nested containers may be refused rather than guessed.
- A single ordinary native vertical collection can be reviewed even if its item names are not in Arrow's public vocabulary. The projection retains bounded, native single-column/direct-row indices for unclipped rows, not unfamiliar item names. Verification requires matching scoped Android scroll metadata and two stable after-observations with at least two overlapping row indices, ordered ranges moving in the right direction, fixed viewport and independent matching frame motion. Rebinding, loading, a new window, a wrong-direction event, missing indices and an adapter refresh alone do not pass. This proves viewport movement, not which record was opened.
- Android scroll events are enabled only for that scoped reviewed attempt, without exposing an extra package or reading event text/source. No poll runs until Android acknowledges dispatch. Refusal, Stop, timeout, disconnection and package changes release the listener. A content-change hint may advance the first proof sample; it never substitutes for a second sample or proves success.
- Visible Assist discovery can offer one reviewed recovery for an active public Search keyboard. It requires a unique focused field; the verifier re-observes the same app/window/display and anchored field. Back is not treated as submission.
- Geometry-only occlusion check distinguishes a confirmed covering window from unknown geometry or a stale target. No action is sent through it. Arrow offers manual interaction or a fresh review, never moves or ignores another window.

**Production path:** Buddy/Assist spoken scroll → PhoneAgentService.offerSpokenScroll → DeviceEngine.observe → DeviceScreenProjection → DeviceScrollSearch.single or PaneChoice.choose → presentDeviceReview → native Approve → DeviceEngine.nativeReviewAccepted → policy.approveFromNativeUser/consume → DeviceActionExecutor.execute → DeviceScreenObservation.withFreshTarget → one node.performAction → bounded DeviceActionVerifier.Poll → verified result only on new, stable evidence. Cancellation invalidates the pending offer, handler and capability; it never claims an earlier input was undone.

### Controlled Android fixture: what to measure

The separate, offline `dev.arrow.catalog/.ScrollStudyActivity` uses ordinary Android ListView and adapter behavior. It does not override accessibility, synthesize scroll events, or grant service permissions. Its app-owned view IDs come from packaged Android resources. Build using the existing `fixture-android/build.sh ... catalog` QA command; never package the study activity in Arrow itself.

1. In a disposable AVD/test device, explicitly start the study activity in the synthetic catalog package. Set `dual_pane=true` in its launch extras to test the two-pane variant; omit for one anonymous list.
2. Scope Arrow Assist to this fixture. In single-pane mode, request “scroll down,” inspect the review, approve once and record **both** the actual UI movement and the receipt. If Android reports no usable delta/range or page-scroll has fewer than two shared rows, the correct result is unverified. Do not substitute manual “Move one row” for an agent dispatch.
3. “Move one row” is a separate manual control for studying OS events/overlap on this Android build. “Reload items without scrolling” mutates synthetic contents without moving the list; this must not validate an earlier reviewed scroll.
4. Repeat with two panes. Confirm named position, choose, rotate before approval and verify no stale action. Before a fresh review, cover a pane with a window: receipt must not report dispatch through the obstruction. Stop during approval and during verification.
5. Report the device/API, which event fields the framework actually supplied, visible row overlap, which pane moved, and whether the verifier correctly abstained. A host fixture, compiled APK or OS event alone is **not** live behavior evidence.

### Remaining verification

- Android 37 compiler/linkage, host fixture evidence and installation are different claims. See the integrated regression report for counts on the final source tree.
- No emulator, handset or real-app result is claimed by this workstream. On Android/OEMs without reliable typed scroll events/ranges (or with large page jumps), the anonymous fallback intentionally remains unverified. Apps without exposed native collection semantics, protected inputs, unknown tabs and opaque surfaces do not acquire new action authority.
- Full-page controls can be occluded by Arrow's own review UI. The same prohibition applies; no exception for Arrow or another overlay. Validate on the OnePlus target before making any support claim.
