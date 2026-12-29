# API 34+ one-shot visual guide

The user reviews a single app/window and control name, then taps the native read-once
button. The engine checks the reviewed observation, focused app, exact window, rotation,
geometry, keyboard and multi-window state and whether the user stopped or left. It refuses
sensitive and unknown editable windows outright. A supported search field is masked with an
opaque padded rectangle before any scaling or inference; no hint overlapping a masked field is returned. No AccessibilityService or Android permission is
added. Android's selected-window screenshot failure, including a secure window, is final:
there is no display-capture, media projection, network or ADB fallback. Android metadata
and OCR filters cannot identify every custom-drawn private detail; the user is asked to
inspect the selected window before approving and no image is ever exposed outside local inference.

The selected window's returned buffer must match the reviewed frame and current capture
time. A temporary software copy is made for conversion and promptly recycled; only the
requested region (clipped at no boundaries: out-of-window requests are rejected), scaled
without stretching to at most the requested long edge (64–1024 px), goes to the existing
local recognizer. Screen coordinates are physical pixels in the current rotation. Before
and after inference the original Android window, tree and geometry must still match.
Changes, app switches, engine Stop, expiry, OCR privacy rejection and ambiguous matches
never produce a mark. Android/ML Kit can finish an already-submitted read after Stop;
its result is ignored and its in-memory bitmap is released on completion. No bitmap,
OCR transcript, editable value or text from the screen is returned or persisted.

A successful read produces at most one numbered guide candidate with current screen
bounds, source `local_visual_guide`, and no action or input capability. “Verified” in this
API means a local visual hypothesis passed the mapping/privacy gates, not a verified
user action or an established icon accuracy. The review UI must clear the marker on
any new window/state event. Each observation can fund only one capture. App build profiles
without a functioning bundled OCR model fail closed. There is no claim to universal icon
detection, visual clicking, redacted image export, or arbitrary third-party UI support.

## Reference review (no code copied)

Inspected actual [Freedive AgentVision.kt](https://github.com/LarryWg/freedive/blob/cb670de257fc8ce84e62dd7118159d6c2af85426/src/control/kotlin/dev/freedive/AgentVision.kt)
and [MIT license](https://github.com/LarryWg/freedive/blob/cb670de257fc8ce84e62dd7118159d6c2af85426/LICENSE).
It checks current model/session and selected window, frame timestamp/dimensions, Android 14+
window capture and secure-window denial. Arrow applies similar guard concepts to its own
original read-once path and existing local OCR/shape matcher. No model feed, frame cache,
remote image, follow-on input or retry on protected capture was adopted.

## Verification scope

`mobile/tests/DeviceVisualGuardTest.kt` checks scope and expiry, private/keyboard/unknown-editable
refusals, search field masking, invalid crops and sizes, screen→crop→screen coordinates for an offset window,
conservative fractional rounding and non-actionable output. Those tests do not establish
physical-device OCR or icon accuracy, secure-window behavior on an OEM build, or visual
highlight timing. Exercise the actual consent→capture→match→mark path and refusal cases
on a supported Android 14+ phone with the OCR-enabled overlay profile.
