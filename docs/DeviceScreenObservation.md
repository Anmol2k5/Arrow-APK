# Device Engine: native screen observation

**Production entry points.** The existing user-enabled Phone Agent service calls
`DeviceScreenObservation.observe(service, selectedPackage, stillAuthorized)`; no second service,
ADB, process shell, root, desktop pairing, screenshot, network, or background recorder. Existing
native review can project an already scanned policy page via `fromPage()`, then independently
resample with `detailed=false` for comparison. Rich and basic observations deliberately differ.

**What is returned.** A locally generated fresh observation ID, elapsed-realtime timestamp, package,
focused default-display application window ID/physical bounds/rotation and dimensions, keyboard
presence, and allowed local semantic nodes with ID, parent, children, role, optional closed-vocabulary
label/description/hint, safe static resource/class metadata, selected/checked/focused and enabled
states, capabilities and bounds in physical screen pixels. Rich mode also reads the native action
mask; the output enumerates only actions the reviewed executor actually supports. A semantic
`TAP` is emitted only for an existing unique native policy target with a recognized navigation name
(including a name inherited from a safe child), not arbitrary text in an app. Play/Pause can also
appear on their exact controls. Element IDs cannot be replayed against a different observation.
The screen summary contains roles/counts, not arbitrary screen text; focus and metadata are not
guessed when absent. A progress control does not by itself prove loading or media playback.

**Redaction and limits.** The tree reader refuses package/window changes, missing nodes, sensitive
accessibility flags, password fields, unrecognized editable fields, WebViews, dialogs, multi-window
use, depth >22, >220 visited nodes or a read exceeding 450ms. Password/financial/system package
exclusions apply even when the selected package matches. Unsupported screen or revoked scope
returns no observation, not a partial permission to act. For search fields the guided scan uses
field metadata, never the field value. Other arbitrary content, private labels, unrelated class
names and unknown IDs are not exposed in the DTO. A process-salted local change fingerprint
detects changes in eligible noneditable labels without exporting them. Editable values and unsafe subtree labels are never even hashed. The detector is not an approval token or a contact identifier.
No logging/persistence or upstream model transfer is added.

**Use and verification.** `withFreshTarget` scans the whole selected window again, checks the
previous structural projection, original card dwell (under 12s), and post-approval read age (at most 750ms), then checks package/window, visibility,
enabled state, occlusion by higher windows and the live lease. It hands only the current node to
the synchronous native executor. No node references survive the callback; no fallback clicks
by coordinate or double-tap emulation. A supported action still needs the native decision and
user review. `matchesCurrentSearchText` can compare *one known permitted expected value* against
one freshly bound unique search field without revealing its value; a reported dispatch is never
considered the proof. App content is untrusted. A selected app can mislabel its own controls,
so this is not universal certification of semantics or sensitive content detection.

**Known limits.** Android 13+; multi-window, WebViews and dialogs fail closed rather than being
controlled. Custom-rendered controls are not invented from pixels. Unknown labels remain
unlabelled/read-only. Some apps or OEMs expose limited semantics. No claims about all third-party
apps, secure-window bypasses, unattended actions, or live-device verification follow from JVM
tests/compilation. Actual speech, overlays, third-party layouts, rotations, and system keyboard
occlusion need matching-build emulator and physical-device runs.

## Upstream architectural references, not copied implementation

- [OpenPhoneUse at db3a107](https://github.com/joungminsung/OpenPhoneUse/tree/db3a107556b8fbf3dc346f7b54e5fce3e36dad07),
  MIT, © 2026 joungminsung. Inspected `service/AccessibilityTreeReader.kt`,
  `PhoneUseAccessibilityService.kt`, `agent/ToolExecutor.kt` and `AgentLoop.kt`: bounded traversal,
  keyboard exclusion, occlusion/region data and re-observation of stale targets. Arrow instead reads
  just the approved package, rejects truncated trees, and publishes a redacted immutable projection.
- [ClosePaw at 75dae26](https://github.com/imoonkey/closepaw/tree/75dae2653f5a6b25d5df51ee7008b0f830de1536),
  Apache-2.0; NOTICE © 2026 ClosePaw Authors. Inspected `platform/AndroidPlatform.kt` and
  `AccessibilityPlatform.kt`: separate snapshot/atomic dispatch APIs and blocked-window privacy
  gates. No reference screenshots, remote traces, virtual displays, source, assets, or dependencies
  imported. The production adapter extends Arrow's existing policy and reader.
