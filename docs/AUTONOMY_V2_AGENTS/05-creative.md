# Agent 5: creative models and teaching

Local branch: `local/v2-creative`. Started from preserved `ce354f9`. No remote writes or workflows. Read the six overnight handoff documents and six engineering reports before changing product code. This report concerns **this branch**, not a claim that all phone scenarios or an Android release passed.

| Working path | Actual behavior | Evidence / boundary |
|---|---|---|
| Sketch Studio → Lift sketch / selected mark to 3D | Uses the real 16:9 drawing geometry, colors, line widths, depth order and pen lifts. Rectangles/ovals are solid; strictly convex closed pen profiles extrude; open/concave/crossed contours stay raised strokes without inventing surfaces. Multi-segment marks retain grouping. The derived model can be edited/saved/exported without modifying the sketch. | Unit cases, rendered React Native interaction with simulated bridge, native JVM pixels/GLB. Text and private titles are not transferred. Fails explicitly rather than truncating over-budget sketches. |
| Sketch Studio → Show turning axis → Revolve selected profile | Generates a **new, solid surface of revolution** from the chosen 2–16-point pen/line profile around the visible board centreline. Uses real sampled radii and heights. Both traversal directions and sides of the axis work. Reversals, crossings, axis-only lines, internal axis touches, unsupported shapes and excessive detail refuse. English/Hindi geometry lesson; no provider required. | Real editable/GLB mesh, rendered sample below. Not a hollow vessel model or a reconstruction of unseen geometry. |
| Scene editor → remove/hide → “put it back” / “इसे वापस लगाओ” | Restores the actual subtree, order, groups and lesson references. An explicitly named last removal can be restored after unrelated material edits without reverting them. Refuses reused IDs, changed parent transforms/locks or conflicting lesson/group edits. | Three unit tests and a rendered viewer interaction. This is bounded session history, not a permanently stored undo log. |
| Model lesson → Explain volume / Volume practice | Selected or uniquely named supported components get an offline English/Hindi explanation, dimensional what-if and numeric quiz with feedback/target highlight. Eleven ideal shapes include arbitrary valid polygon extrusions and variable-radius lathes. Dimensions come from the actual scene, including its profile normalization. | Formula independently checked by integrating triangles from 11 native meshes. Planar forms agreed to float precision; maximum observed curved approximation gap 1.024%. These are ideal cubic model units, **not** physical measurements, assembly capacity, or mechanical analysis. |
| Local voice → open previous/named saved project → highlight its part | Exact stored title or most recently saved project other than the currently open one. Does not search drafts, accounts or Files. Rejects collisions, asks on ambiguous/hidden parts, keeps unsaved geometry edits. One-shot on-device Buddy handoff uses a fixed URI and no speech in notifications; a selected remote recognizer may not use this native route. | Pure Java parser + expiry/one-shot tests, TS selection and real React shelf round trip. Does **not** prove a live microphone recognized any phrase. |
| Renderer ownership and recovery | Delayed picks/status from a previous scene, wrong owner, missing revision, unpresented targets or replaced document (including A→B→Undo A) are not trusted. Geometry and receipt ownership are separate from dispatching an edit. | Real React event sequence including a renderer failure arriving during another edit, reopen with restored selection, and late speech callbacks; native render separately verified on host. |

## Previous failure audit

- `U3D_AIRCRAFT_RECOLOR_PIXELS`: previously the device test said “make it blue” with no selected part. A multi-part scene **must** clarify this. Confirmed no mutation; deliberate “paint whole model blue” changed **2,451/2,451 foreground pixels** on the whole civilian airliner in a fixed-camera native CPU render, no background or pick-ID changes, identical triangle count (26,460). Undo exactly restored pixels and GLB bytes.
- `UNIVERSAL_DOC_REOPEN` / `MISSING_EXPECTED_CONTROL`: verified the actual JS shelf serializer, reopened geometry, restored selection, matching renderer receipt, bookmark state and escaped stale previous-mount receipt on this branch. This is **not** a rerun of the Android Files picker or the Filament GPU test. Historical results at another SHA are not promoted to final-build success.

## Verification

`cd mobile && npm run typecheck`; `node --test --test-concurrency=2 --test-reporter=tap mobile/tests/*.test.mjs`; `node qa/teaching-component/check-universal.cjs`; `bash qa/wake/test-invariants.sh`; `bash scripts/ci/test-universal-native.sh <locked-json.jar> <evidence>`.

- Full app suite on this branch: **452 passed, 0 failed, 0 skipped** (13 new named tests above the 439-test source baseline). TypeScript, React creative interaction and six standalone wake/foreground invariant checks also passed.
- Native suite: 59 actual CPU-rendered showcase scenes; 77 Khronos validation results. The new exports had **zero errors and zero warnings**. The previously documented palette validator warnings were checked against the exact expected pair and its separate KTX decode passed.
- Relief samples: 20 nodes / 2,622 covered pixels / 69 shaded colors / 13,676-byte GLB; 8 nodes / 3,137 pixels / 26 colors / 10,592-byte GLB.
- Drawn turned profile: 1 real mesh / 6,952 covered pixels / 18 shaded colors / 12,404-byte GLB.
- [Small native pixel, GLB and measurement evidence set with checksums](evidence/creative/). All images here are production **CPU fallback** output from the host JVM; none are Android screenshots.
- The rendered component test uses the real React product, gestures, shelf serialization, edits and lesson state, but simulates RN native events, TTS, Files and storage. Other agents own integrated APK packaging and device testing.

## Source checkpoints

`d983ae3` sketch relief; `aecdd28` frame/pick ownership; `91f16e1` native aircraft/relief verification; `e5f5d2a` component recovery; `b78bd81` geometry teaching/independent mesh integration; `44227b7` actual saved-project voice handoff; `a18c1c3` user-outline revolution; `0675dca` exact frame-generation and spoken-answer lifetime across Undo.

## Physical acceptance still required

On the same final Overlay APK on the OnePlus/OxygenOS device: verify native Filament presentation and selection after rotate/home/return; repeat whole-aircraft color delta and undo; create a fresh 2D relief and turned outline, save and reopen; export GLB/PNG/JSON with Android Files, re-import from Files including after candidate reinstall; check external GLB viewer; interrupt Hindi narration, restart Arrow and confirm interrupted audio does not resume; exercise actual offline ASR and named-project handoff. Simultaneous arbitrary visual/voice controls, stylus pressure, smooth real-device FPS and physical file chooser receipts were not measured here.
