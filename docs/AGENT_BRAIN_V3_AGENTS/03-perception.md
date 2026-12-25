# Agent 3: Screen perception and visual reasoning

Local implementation checkpoints: `2ff38ad` (scene, transitions and Buddy answer), `7031c98` (privacy-first acquisition and indexed references), `69b5255` (one-shot color, search glyph, layout variants and OCR fusion). Based on the integrated V2 tree. No network, new permissions or input dispatch added.

## What changed in production

| V2 behavior | V3 behavior | Verification |
|---|---|---|
| Counts of accessible node roles and scoped lookup | A snapshot adds a fixed scene role, confidence category and structured basis. Uses owned resource landmarks plus structural peers, observed ordering, selected tabs, loading announcements or opaque dialogs. Missing/conflicting or private evidence abstains. | LOCAL TEST PASSED |
| Basic changed/unchanged wait | Distinguishes stale inspection, package, window, display, modal, keyboard, loading, list, geometry, state, content, stable. Stable is not an execution receipt. Declared loading withholds action targets. | LOCAL TEST PASSED |
| Sensitive node metadata checked while traversing/reading | A bounded metadata-first traversal of one scoped Android hierarchy checks package/window, sensitive input spans/IDs, credentials, permission and timeout before projecting permissible labels. A late password field invalidates the entire pass. A visible modal yields only an opaque marker. No labels read during metadata traversal. | LOCAL TEST PASSED; ANDROID SDK COMPILED |
| First/second row and named controls | Previous/next selected tab follows Android collection order, including RTL. “Below selected” requires a visible adjacent nonoverlapping row in the same indexed single-column container. Re-resolves revision-local ID and rejects changed, covered, unsafe, overlapping or duplicate candidates. | LOCAL TEST PASSED |
| Icon/text guides | A new local circular-lens/handle fit supplements the existing search template only when prior matches and an independent geometric fit agree. Closed-ring/no handle and detached/competing silhouettes remain insufficient. | LOCAL CORPUS TESTED |
| No measured color support | Optional “blue button” guidance: require one reviewed window, 1–12 eligible semantic button regions, blue interior across quadrants, contrast against surroundings and whole-window local OCR privacy/conflict checks. A text label cannot substitute for pixels. A matching result is a guide, not an actionable target or proof of underlying function. | LOCAL TEST PASSED; ANDROID SDK COMPILED; NOT DEVICE VERIFIED |

**Entry points**: visible native Guide → `AgentScreen.scan` → `AgentSafeTraversal` → immutable `AgentScreenPolicy.Page` → `AgentBuddyScreen.answer`. Projection through `DeviceScreenProjection.snapshot` and native discovery uses `Page.compactSummary()`. A read-only color request that lacks tree evidence follows the existing one-shot native approval, `DeviceVisualContext.readApproved`, `AgentVisualPerception.locate`, `AgentVisualHint`, and existing observation-bound guide result. No raw label, title, screenshot or target coordinates are sent to an AI provider by these changes.

**Examples** (during a user-started review of a supported, foreground window): “Which screen am I on?”, “यह कौन सी स्क्रीन है?”, “Where is the previous tab?”, “Where is the item below the selected one?”, “Where is the blue button?”. These questions do not open a tab or press a button. The last requires compatible Android window capture and separate visible approval; a matching build and accessibility permission alone aren't sufficient.

## Executed verification

- Ran the existing `mobile/tests/run-agent-proof.sh` and equivalent final Kotlin/JDK 17 compilation and execution of `AgentPlanTestKt`, `AgentScreenPolicyTestKt`, `AgentActionProofTestKt`, additionally compiling production `AgentScreen` against Android SDK 37. All passed. Fixtures cover privacy-first traversal (zero projected labels before a late sensitive node), cancellation, modal, bounds/depth, duplicate selection, RTL, stale snapshots, IME, overlay, rotation, mixed-role evidence, independently wrapped layouts, foreign namespaces, and moving evidence.
- Compiled the actual Java and Kotlin role, Android image crop, recognition and color/OCR adapter paths against SDK 37 and existing Android build dependencies; this is not a substitute for invoking them on a phone. Existing Java `ScreenTextTargetsTest` and icon `Guards` passed, including measured fill/label-only/conflict, bad dimensions, opacity, tint, unrelated backgrounds and no-handle refusal. Existing `scripts/ci/run-arrow-tests.sh` includes these tests.
- Ran `ARROW_ICON_ANDROID_PLATFORM=<SDK platform directory> bash phone-guide/tests/icon-perception/run.sh` on real independent icon artwork rasterized at 18/24/42 px, light/dark. These are icon patch evaluations, **not** measured recall on third-party app screenshots. Tested code was tuned using the Adwaita corpus; do not present it as an unseen benchmark.

| Corpus | Correct / positive V2 | Correct / positive V3 | Wrong positive labels V3 | Unrelated negatives withheld V3 |
|---|---:|---:|---:|---:|
| Standard Adwaita | 86/114 | 86/114 | 0 | 60/60 |
| Muted/offset Adwaita | 62/114 | 66/114 | 0 | 60/60 |
| Android platform vectors | 60/72 | 60/72 | 0 | 30/30 |
| Muted/offset Android | 32/72 | 32/72 | 0 | 30/30 |

Remaining positives were **abstentions**, not identified controls. Unsupported glyphs, partial/colorblind/system-themed fills, non-semantic custom controls, nested grids and sparse layouts can remain unresolved.

## Boundaries and device acceptance

No remote screenshot inference was enabled. Unsupported/private/password fields, restricted applications (including OS permission/settings), ambiguous contacts and payment walls are not to be classified by reading private contents. The app-settings category describes in-app public controls, never a bypass to system Settings. Capture may additionally be denied by Android. No unreviewed gesture or transformation from a visual match to action was added.

**REMAINING / PHYSICAL DEVICE NOT VERIFIED**: On the final exact APK and test fixtures, check actual accessibility service and window screenshot permission, panel clipping and color rendering under OxygenOS dark/light palettes; rotate/switch app/raise keyboard while a one-shot read is pending; ensure pending marks disappear after Stop and on visibility loss; verify a secure window and a test credential form produce no image/target; confirm a duplicate color or no measured fill yields no mark. Third-party app UI completeness, exact playback state, arbitrary views and device latency are not established by the host tests.

## Second-wave interruption audit

Production fixes from this audit:

1. A platform or Compose popup might expose only an ordinary layout. Exact dialog/sheet class and structural-ID matches now withhold it before reading contents; ambiguous layouts are not permission to act. An ordinary third-party `buttonPanel` is not itself sufficient. Multi-application window contexts stop the general native scan before projection.
2. The narrow signed YouTube equality receipt had its own single-pass traversal. An earlier header might previously have been read before a later sensitive node was detected. It now preflights the complete bounded hierarchy, resource ownership and sensitive metadata with the same reader, and rechecks consent immediately before the only authorized header comparison. The focused test uses its production metadata gate and verifies **zero header reads** across eight late-sibling refusal cases.
3. Previous/next and indexed row marks could survive a third row occluding the target. These now abstain on overlaps. Generic Guide marks and one-shot visual reads wait out declared loading; no stale mark while a spinner overlays old rows. The lower-level post-action evidence rule also rejects foreground window swaps, orientation/display changes, modal/Web/private fields and loading independent of the higher-level controller.
4. Regression cases run the actual production policy on an unfamiliar synthetic package and cover same-layout new revision, different package/window, same-size rotation, landscape resize, split screen, duplicate geometry, injected labels, late sensitive fields, opaque sheets, and a loading overlay. Native SDK 37 focused compile and all three existing proof suite mains passed. This does **not** assert end-to-end third-party app or system-level instrumentation coverage.

**Host timing** (one warm process per configuration, busy shared Java host, 60 warm-ups and 150 measured iterations each; compare allocations more confidently than timing):

| Operation | Before this wave’s fast path: p50 / p95 | After: p50 / p95 |
|---|---:|---:|
| 147-node policy page + native observation DTO | 10.866 / 27.308 ms | 6.923 / 24.097 ms |
| Recognize scene on a fresh 146-node unfamiliar catalog (classification only) | 1.457 / 7.595 ms | 0.776 / 9.734 ms |
| Resolve adjacent indexed row + enforce current element revision | 0.104 / 0.529 ms | 0.059 / 0.314 ms |

Median allocation in the whole observation fixture fell from 1520.7 to 1250.6 KiB. The second run’s scene p95 was **higher**, so no across-the-board latency gain is claimed. Reproduce via `ARROW_KOTLINC=/path/to/kotlinc bash qa/perception/run-benchmark.sh`. These measurements exclude Android binder, real screen parsing, image capture, provider and audio latency.

**Security limitation:** Android can refuse screenshots of a secure window. This is not a general-purpose accessibility signal that exposes every app’s window flags. Semantic processing relies on user-selected, supported windows and OS-provided sensitive-node/input metadata plus conservative local refusals; a third-party app’s incorrect accessibility declarations cannot guarantee its contents are safe. No new remote inference, screenshot polling or permission bypass is used.

## Continuation from frozen V3 candidate (visible-row generalization)

**Implemented, local test passed, Android SDK compiled.** No additional permissions, provider, screen capture, action vocabulary or unattended interaction were introduced.

- During the existing reviewed local Guide, “Where is the third visible video?” / “Point to the 3rd fully visible video” / “तीसरा दिख रहा वीडियो कहाँ है?” now use a bounded 1–10 visible ordinal. Visually indicated rows after scrolling are not described as the global first/second/latest result. This resolves independent public tree layouts: explicit consecutive row indices (including an arbitrary offset after scrolling), verifiable hierarchy wrappers, and an unindexed direct-child layout of a recognized Android ListView/RecyclerView whose row purpose is declared by exact app-owned IDs. The latter is not a universal custom-rendered-control recognizer.
- A single vertical list, unique row evidence, declared public Video/Result semantics, valid ancestry, complete reported bounds, one-column geometry, absence of confounding interactive siblings, and current revision are all necessary. Unsupported grids, duplicates, conflicting types, nested controls, missing ancestors, mixed indexed/unindexed rows, protected/private descendants, clipping in the middle, opaque dialogs, keyboards and loading abstain. A clipped edge row cannot count as a fully visible entry. Android may preclip bounds before exposing them; the result accurately refers to **fully reported** rows, not visual pixels or upload/ranking metadata.
- The new `visibleRow` result is an ephemeral `ElementId` consumed only by `AgentBuddyScreen.answer`; there is no new planner action. For Android-reported rectangles needing clipping, the reader records a Boolean. A capability card's blind fingerprint now changes if this Boolean changes even when clipped bounds happen to coincide. Previous/next row and absolute ordinal marks also reject observed clipping.
- Standalone BuddyRead (used when no selected-app Assist panel is active) retains the actual existing review prompt, 10-second window and no screenshot/dispatch. A new publication fence requires two distinct same-window fresh observations of an unchanged layout/result before marking. After a changed sampled layout it clears the old mark, then needs a new consistent pair. It binds orientation, window geometry, session and current question, fails on late/duplicate results, and stops on rotation (including equal-size 180-degree rotation), keyboard/window loss or Stop. It still samples locally; latency to detect content movement is not zero. Tutor and control-tour paths likewise refuse display changes and private/unsupported fields; Tour excludes observed clipped controls.

Regression verification: exact new Kotlin workstream compiled against actual Android SDK 37 and the previously built exact source candidate's module dependencies (no production claim based on stubs). Existing AgentPlan, AgentScreenPolicy, AgentActionProof, AgentTutor and DeviceScreenProjection host mains passed; additional ordinal fixtures cover reordered children, visible ranks after index 40, alternate widths/offsets, wrappers, declared direct-child layout, foreign/ambiguous controls, clipping and bounds. Standalone publication fixtures cover stable/moved/same-size rotation, stale callbacks, package/window change, IME and Stop. No AVD or physical device run here; actual Guide timing/marker placement on OxygenOS, third-party row structures and interrupted user interaction must still be verified against the final combined APK.

## Continuation from f6141a2: sparse three-dot overflow recognition

Implemented a conservative local geometry fit for three-dot overflow-style glyphs. Previously the general normalization floor rejected many valid small, muted dots when the Android icon-button's hit region was much larger than the glyph. The revised classifier **does not lower the general floor**: an exception requires exactly three complete compact connected components, comparable area/diameter, same-axis centres, regular pitch, sufficiently separated blobs, a strong *measured disk-mask pixel overlap* and an independent existing MORE template score. The ordinary class-margin, negative-template veto, opaque/flat-background, minimum contrast and three-threshold stability rules still apply. It rejects extra specks, bent/uneven spacing and grip grids. No raster from the holdout is included in the APK.

The actual reviewed Guide route now separates labelled hamburger `Menu` from `More options`/overflow. “Where are the three dots?”, “3 dots kaha hai”, “तीन बिंदु कहाँ है?” and “और विकल्प कहाँ है?” enter the existing one-shot local Guide fallback only when semantic lookup is missing and a declared unlabelled candidate exists. Contradictory or duplicate declared overflow controls suppress shape fallback, rather than guess another button. Pixel guidance says "possible three-dot (overflow-style)" and "Its function is not verified"; it does not tap. Android capture authorization, protected-window refusal, local OCR privacy/conflict guard and stale-observation verification remain the existing implementation.

**Executed development corpus tests, same fixture protocol as above** (light/dark, size and tint variants):

| Corpus | Before correct positives | After correct positives | Wrong positive classes after | Negative abstentions after |
|---|---:|---:|---:|---:|
| Standard Adwaita | 86/114 | 86/114 | 0 | 60/60 |
| Muted Adwaita | 66/114 | 66/114 | 0 | 60/60 |
| Standard Android SDK vectors | 60/72 | 60/72 | 0 | 30/30 |
| Muted Android SDK vectors | 32/72 | 38/72 | 0 | 30/30 |

Muted Android overflow alone improved **0/6 → 6/6**. Other classes' aggregate recognition counts are unchanged on these corpora. The final detector passed existing corpus guards plus sparse horizontal/vertical, extra blob, bent/uneven spacing and grid rejection controls.

**Independent holdout evaluation**: use `bash phone-guide/tests/icon-perception/run-more-holdout.sh f6141a2` with JDK17, Inkscape/librsvg and installed KDE Breeze icon theme. The script rasterizes the predeclared three distinct overflow SVGs (22/24/32 artwork; distinct file hashes) and nine other real icon assets, including list, grip and directional controls. It generates 144 padded image variants at previously unused 17/26/39 px sizes, two themes and two contrast ranges; baseline and candidate consume exactly the same pixels. Candidate detector was frozen before inspecting outcomes and not retuned against this set.

| Targeted overflow holdout | Before MORE recognition | After MORE recognition | Wrong positive classes | Negative crops not misidentified as MORE |
|---|---:|---:|---:|---:|
| Strong contrast | 0/18 | 12/18 | 0 | 54/54 |
| Muted contrast | 0/18 | 8/18 | 0 | 54/54 |

No new unrelated label appeared on a held-out confounder; remaining positives abstained, including tiny artwork. These are correlated crop variations from independently authored icon assets, not 144 independent phone screenshots or calibrated probabilities. Test artwork is read at runtime, not redistributed. The classification/Guide source and baseline were independently compiled with actual SDK37 and the f6141a2 module dependencies; focused AgentScreenPolicy tests pass. No APK/physical-device verification was performed in this perception worktree.

**Remaining device check:** on the combined APK, open a consenting public screen with an unlabelled Android icon-button and a separate labelled hamburger; verify the exact requested overflow is locally highlighted only after the existing 1-shot visual review. Test dark/light themes, 18px/24px-scale glyphs, a drag grip, duplicate overflow affordances, a dialog, revoked capture and immediate Stop. Three real dots can also denote pagination or another function; never infer actual menu behavior from geometry alone. The Guide must abstain on uncertain controls and never dispatch this inferred shape.
