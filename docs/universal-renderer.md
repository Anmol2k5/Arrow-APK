# Universal 3D: Android render and export boundary

The existing 2D sketch and legacy 3D canvas are not replaced. A nonempty `universalScene` prop mounts one native `UniversalSurface`; ordinary rotation, zoom, per-frame animation, and picking never round-trip scene geometry through React. The same standalone Android view can run inside an Arrow-owned compact presentation.

## Why direct Filament

Arrow uses [Filament](https://github.com/google/filament/tree/v1.75.0), not a screenshot, WebView, cloud renderer, or Flutter/Unity runtime. Both official Maven Central AARs are pinned to **1.75.0**, the last checked compatible Java-binding release before Filament began pulling Kotlin stdlib 2.4.0. Expo uses Kotlin compiler 2.2.0; CI caught the actual metadata mismatch at compileReleaseKotlin. Both 1.75.0 Gradle module metadata files resolve no Kotlin dependency, and their AAR metadata requires only compile SDK 1. The renderer uses the 1.75.0 ClearOptions.clearColor API. Filament's sample [ModelViewer](https://github.com/google/filament/blob/v1.82.0/android/filament-utils-android/src/main/java/com/google/android/filament/utils/ModelViewer.kt) was consulted for Android resource ownership; no sample code/assets were copied. [SceneView v2.3.0](https://github.com/SceneView/sceneview-android/blob/v2.3.0/sceneview/build.gradle) is Apache-2.0 and viable, but this version also adds Compose, Fragment/KTX, Fuel, filament-utils, and a separate Filament 1.56.0 pin. The existing Expo app needs none of these to show local editable models.

| Official artifact | SHA-256 of published AAR | Uncompressed ARM64 JNI |
| --- | --- | ---: |
| filament-android | `cfda4dc400147daf9d7433aee71034b644bf01e928a5bc2fe8f84f53e569d73e` | 3,147,928 bytes |
| gltfio-android | `1db729e7e3b372eb00f09cf20a03e6a6ea539a74f640faeb15e3ecaeeba25dc3` | 2,838,848 bytes |

This is the actual library payload, not an estimate of total download or installed app size. Both publish x86_64 for the GPU instrumentation gate too. The upstream [Apache 2.0 license](https://github.com/google/filament/blob/v1.75.0/LICENSE) is packaged in Android assets. [Upstream third-party components](https://github.com/google/filament/tree/v1.75.0/third_party) retain their licenses. No proprietary model or network resource is needed.

## Pipeline and guarantees

- A bounded, cancelable worker validates the declarative scene and packs indexed glTF geometry. Invalid edits cannot silently replace the previous valid scene. Imported assets must be locally selected, validated, self-contained GLB; the renderer does not resolve arbitrary URLs or file paths.
- Native semantic transforms own translation and rotation. Child parts inherit both; a parent's visual dimensions apply only to its own child mesh. Full mesh bounds drive aspect-aware fit and near/far clipping. Each semantic id survives into Filament picking, the outline/highlight marker and node focus. An external imported asset does not acquire invented editable semantic ids.
- Filament provides depth, real geometry, opaque/translucent PBR base-color materials, directional light and ambient irradiance. SSAO and shadows are disabled on low-memory devices. Quality is selected from Android’s low-RAM flag and ActivityManager memory class, with 96/256/512 node ceilings. There is **no** benchmark-backed claim of a fixed 60 fps.
- Drag orbits; pinch and two-finger pan work together. Reduced motion suppresses automatic native animation; pause freezes playback time. Hidden/unmounted panels stop frame callbacks. Static viewports stop submitting frames after presentation. Dispose tears down loader, resources, materials, entities, engine, and swap chain.
- If the supported graphics driver fails to initialize or present a texture, procedural scenes use a real 224×224, depth-buffered CPU triangle rasterizer on a worker, not an image stand-in. Alpha uses ordered dithering. Fallback is identified to the UI. Arbitrary imported GLB does **not** have a CPU importer; unsupported fallback is reported. Neither fallback quality nor host timings establish mobile GPU performance.
- Native statuses include Java UTF-16 hash of the exact document (or `asset:<digest>`), so stale events can be ignored. Only a presented frame reports GPU readiness; software readiness is reported from drawing. The hit result has the same revision.
- Export uses an explicit Android system create-document picker. GLB writes actual embedded bytes; JSON preserves the recipe; PNG reads only the exact presented and visible in-app model frame plus its markers. PNG is capped at 1280 px on the longer side and does not capture the rest of the phone. Output is read back and byte-compared through the existing export file boundary. Opening the picker, permission denial, cancellation, out-of-budget and stale frames are not successes.

## Reproduction and evidence boundaries

`scripts/ci/test-universal-native.sh` exercises the production mesh, GLB, asset guard, motion, camera, depth, per-pixel picking and software projection. The native camera tests include aspect changes, fitting, zoom, pan and focus. The CPU pixel tests require composited parent transforms, independent scale, depth ordering, real hit ids, motion and visibility; the showcase check renders multiple full lesson recipes. Java graphics source and the test probe can be compiled directly against the actual **SDK 37** Android API jar and the two pinned AAR class jars, without replacing Filament calls with stubs.

The separate Android `UniversalRenderCheck` reads the real Filament texture of an attached production view, checks two differently coloured meshes, animation, update and reattachment, and explicitly rejects software fallback. Only an actual passing emulator run and its pixel evidence qualify as an Android GPU result. Neither a host-rendered preview, a packaged JNI library nor a successful APK compile proves that. Physical-device gestures, OEM GPU/thermals, system picker storage, accessibility and battery remain device acceptance items.

## Production integration: lifecycle, performance, animation and bookmarks

Filament initializes only for a visible stage with a validated document or asset.
Detaching or releasing destroys its native resources. A hidden stage stops rendering immediately;
after a 1.2-second grace period (or earlier under background memory pressure) it drops the
GPU instance, software buffers, and pending work. Resuming restores the validated model and camera
but **does not trust the old texture**: a freshly timestamped frame is required. Changing documents,
camera, projection or surface invalidates capture. An unsupported driver uses the existing software
fallback for procedural documents, never a stand-in image for imported assets.

Critical foreground memory pressure recreates the GPU with the low-tier lighting/resolution
options without dropping existing edits. The low tier disables shadows and SSAO; medium uses a
512-pixel shadow map, high uses 1024. FXAA is enabled on all tiers; high requests 2× MSAA (actual
sample count is driver-dependent). Repeated opaque geometry/material candidates enable Filament's
own automatic instancing; Filament decides which primitives can actually batch. Paused native
transforms are not resubmitted for every camera movement. The CPU fallback reuses its private
depth, hit and color work buffers and never shares the active hit map with a writing worker.

An imported, locally vetted embedded clip can play its **first** finite, nonzero clip (up to 24h)
with the existing explicit play/speed/pause/reduced-motion state. The gltfio animator is acquired
before releasing the original source, and supports updating admitted skinned joints. Multi-clip
selection, blending, skeleton authoring and arbitrary external animation files are not supported.

For a visible presented exportable stage, the host can call the main-thread-only
`UniversalSurface.cameraBookmark(exactScene)` and `restoreCamera(exactScene,json)`.
The compact v1 bookmark contains only projection and seven bounded numeric values (target,
focus radius, span, yaw, pitch). It contains no pixels, prompt, or model credentials. Stale or
hidden view, bad projection, out-of-range numbers and incomplete bookmarks are rejected, without a
partial camera move. Export to bitmap is subject to the same exact presented revision.

The changed APIs compile against real Google Android API 36 and both pinned Filament 1.75.0 AAR
class jars. Host tests cover bounded camera round trips, rejected poses, primitive reuse hints
and fallback pixels. These do not establish Android GPU, memory, battery, or device frame timings.
