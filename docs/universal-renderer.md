# Universal 3D: Android render and export boundary

The existing 2D sketch and legacy 3D canvas are not replaced. A nonempty `universalScene` prop mounts one native `UniversalSurface`; ordinary rotation, zoom, per-frame animation, and picking never round-trip scene geometry through React. The same standalone Android view can run inside an Arrow-owned compact presentation.

## Why direct Filament

Arrow uses [Filament](https://github.com/google/filament/tree/v1.82.0), not a screenshot, WebView, cloud renderer, or Flutter/Unity runtime. Both official Maven Central AARs are pinned to **1.82.0**, compiled against Android SDK 37. Their published metadata requires compile SDK 37. Filament's sample [ModelViewer](https://github.com/google/filament/blob/v1.82.0/android/filament-utils-android/src/main/java/com/google/android/filament/utils/ModelViewer.kt) was consulted for Android resource ownership; no sample code/assets were copied. [SceneView v2.3.0](https://github.com/SceneView/sceneview-android/blob/v2.3.0/sceneview/build.gradle) is Apache-2.0 and viable, but this version also adds Compose, Fragment/KTX, Fuel, filament-utils, and a separate Filament 1.56.0 pin. The existing Expo app needs none of these to show local editable models.

| Official artifact | SHA-256 of published AAR | Uncompressed ARM64 JNI |
| --- | --- | ---: |
| filament-android | `37b95538688122a396d3130d21d968ddc28131b5082752c35304ba6e7972641a` | 2,873,160 bytes |
| gltfio-android | `1ca92fce03f43b25def181c3718be194d2270fb495118222c21fbba01203b58f` | 3,254,592 bytes |

This is the actual library payload, not an estimate of total download or installed app size. Both publish x86_64 for the GPU instrumentation gate too. The upstream [Apache 2.0 license](https://github.com/google/filament/blob/v1.82.0/LICENSE) is packaged in Android assets. [Upstream third-party components](https://github.com/google/filament/tree/v1.82.0/third_party) retain their licenses. No proprietary model or network resource is needed.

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
