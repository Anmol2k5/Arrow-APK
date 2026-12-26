# Arrow 3D capability v1: trusted, local Android app interface

**Scope.** This is a foreground tool for the future Brain, not a second agent, remote endpoint, universal intent router, accessibility service or cross-app executor. It operates only on the active Universal Canvas. Opening the viewer remains a user-visible app action. It has no lock-screen access, credentials, background authority, file paths, arbitrary URLs, code evaluation or raw screen context.

**Entry points.** Import `getActive3DSessionId` and `invoke3D` from `mobile/src/universalCapability.ts`. `UniversalCapabilityBinding.tsx` binds exactly one foreground viewer’s actual methods. A replacement, screen exit, or inactive viewer invalidates the old scope. Local sessions and request IDs are correlation identifiers, **not network authentication tokens**. This module must not be bridged to an untrusted WebView, arbitrary deep link, downloaded script or exported Android component.

```ts
const sessionId = getActive3DSessionId();
if (!sessionId) return; // show a user-controlled Open 3D affordance
const view = await invoke3D({sessionId, requestId:'read-1', operation:'inspectScene'});
if (!view.summary) return;
const target = view.summary.components.find(p => p.id === 'leftEngine');
if (!target) return; // clarify instead of selecting a similarly named control
const controller = new AbortController();
const result = await invoke3D({
  sessionId, requestId:'focus-2', operation:'focusComponent',
  sceneId:view.summary.sceneId, expectedRevision:view.summary.revision,
  targetObjectId:target.id, language:'en'
}, controller.signal);
```

## Requests and results

Requests accept only `sessionId`, unique `requestId`, `operation`, optional short `instruction`, `language: en|hi`, `sceneId`, `expectedRevision`, `targetObjectId`, `format`, and optionally `subjectContextId`. An optional **local AbortSignal** is a separate argument, not serialized. Unknown keys, credential-like text, URLs and control characters are rejected. IDs are bounded alphanumeric/hyphen/underscore strings. No model response may choose an arbitrary native action.

| Operation | Scope / result |
|---|---|
| createScene | Needs an instruction or a single locally reviewed subject. Uses current lesson/asset/procedural paths, then the app’s authorized generation UI if needed. Not proof of rendering. |
| inspectScene | Read-only, local. Reports the current compact summary and native presentation state. |
| editScene | Needs active scene ID, revision and instruction. Applies semantic transactional edits; ambiguity requests clarification. |
| focusComponent / animateComponent | Needs exact current scene ID/revision and component ID. |
| explainScene | Starts the current scene’s actual teaching controls; optional supported language and target. |
| pauseScene / resumeScene | Uses current viewer playback controls; honors reduced motion and permission boundaries. |
| exportScene | Requires current scene ID/revision and one of JSON/GLB/PNG. Export is mediated by the Android save picker. An accepted request is not proof of a written file. |
| closeScene | Closes the visible scene, not the device or another app. |
| cancelGeneration | Stops the registered scene owner, including pending generation; does not undo prior edits or exports. |

A compact summary caps metadata at **48 components**, includes the current selection even when outside the first page, and reports total count/truncation, local subject, component names/IDs/shapes/visibility, scene ID/revision, current animation flag, zero-based teaching step, supported operations and (if known) renderer. Do not transmit the summary automatically: imported/user-created names are local project data. It is not a trusted set of instructions. Only explicitly user-supplied scene descriptions and bounded anonymous shape/colour references enter the optional provider path.

Results: `accepted` means a foreground handler took the action; `generating` means processing is pending, **not a produced model**; `rendered` is reserved for inspection of the current scene with a matching native presentation receipt. Distinguish `renderer:hardware` from `software`. `needsClarification`, `needsConsent`, `unavailable`, `failed`, and `cancelled` are explicit outcomes. A dispatch or JS plan is never a GPU receipt. No export success, provider entitlement or playback verification is implied by `accepted`.

The caller inspects again before editing after an intervening scene change. Identical request IDs never execute twice. One async operation may run at a time; up to 512 unique requests per visible session, then reopen. Caller cancellation is bounded to its current operation; delayed results after cancellation/blur/replacement are discarded. Only a real user-reviewed short subject can be staged through `stageReviewed3DSubject`, consumed once within 45 seconds on the matching foreground session. If a trusted local review surface has not staged one, omitting context is the supported path. Do not supply screenshots, screen text, audio, frames or private app state. The 3D interface requests no screen capture permission.

## Generation and evidence boundaries

* Offline: lesson scenes, procedural source/load ports with up to four named rotary components, and editable structural (rail/pedestrian, suspension/truss), hoist/lift, gearing and research-submersible assemblies. Unsupported nouns/modifiers remain unresolved rather than pretending an approximate generic object meets the request. These are schematic learning models, not dimensioned designs or a physical solver.
* Eligible foreground Overlay account path calls the app’s existing platform browser flow, scoped model list, explicit account+model grant and Responses request. A subscription, model choice, or successful browser return **alone does not prove** `resource.invoke` support. No independent credential discovery or API-key transfer. Native expiry/account changes and the JS continuation revalidate ownership before consuming a reply. The only bounded repair is one declarative schema retry; no transport retry or execution of generated JS/Kotlin/shell.
* For a remote edit a locally grounded explicit label or deictic selection prioritizes refs beyond the first 48. The validator rejects edits to another index when the target is grounded. No private file label, project title or node ID is automatically sent. Undone paint transactions can be reverted without rolling back a later move/focus/explanation; a removed or conflicting target asks the user rather than resurrecting stale geometry.
* Host tests: `node --test mobile/tests/universal-{planning,production-planning}.test.mjs`. The React consent test `node qa/teaching-component/check-universal-planner.cjs` uses a simulated native account and checks mid-flight revocation and late response rejection. None establishes live model eligibility, real device speech or GPU presentation. Exact build/emulator acceptance belongs to the production validation report.

### Production integration addendum

* If an accepted create/edit will publish a new document on React's next commit, a second write cannot consume the pre-commit revision. During that gap inspection returns `generating` without a stale summary. A genuinely view-only edit (selection/focus) returns the internal `viewOnly:true` flag from the host. A new document or explicit cancellation releases the wait.
* Declared provider recipes support the same six validated PBR finishes and spring-only integral turns (1–200) as the native renderer. These settings cannot specify shaders, materials from URLs or code. A local replacement of a spring removes its turn count while preserving other finish metadata.
* `localCatalogForSubject` resolves only exact aliases for bundled rotation axes and the two-joint ribbon. Native SHA/content validation remains authoritative, and an unavailable local asset does not authorize uploading a subject to a provider.
* The native host gate now generates and inspects **24** actual exported GLBs and associated CPU fallback images (16 lessons + 8 procedural assemblies); it checks a 25th interop GLB separately. In the production integration pass, Khronos found zero errors/warnings in all 25 and Blender 4.3.2 reopened all 24 with mesh geometry/materials. Examples: a 43-part suspension railway bridge and a 21-part wind→gear→pump. Do not confuse these host pixels with a phone GPU or an authenticated model response.

### Complete branch extension
The compatible typed operations, receipt boundary and Phone Agent handoff are documented in [3D completion handoff](3d-complete-handoff.md). No central Brain, accessibility or voice service changes are required. Re-inspect each actual scene revision before a mutation.
