# Universal 3D reference audit

Actual source paths inspected on public GitHub (Dec 24, 2026). Repository licenses are not blanket asset licenses. The implementation uses original Arrow procedural mesh and lesson code; it does not copy any new third-party desktop script, unlicensed source, DLL, or commercial model. The only newly bundled model asset is the explicitly attributed CC BY 4.0 Khronos Orientation Test, adapted to a self-contained local container; see universal-3d-assets.md.

| Repository | License / source inspected | Decision |
|---|---|---|
| [OpenClicky](https://github.com/prasanthsasikumar/openclicky) | MIT, `3893bf7`, `draw-stage/figure3d.js` and DrawStageLesson.swift | Existing gear/helix adaptation already attributed; material, data-driven lesson and geometry ideas studied, no newly copied code. |
| [Freedive](https://github.com/LarryWg/freedive) | MIT, `cb670de`, `src/control/kotlin/dev/freedive/AgentGeometry.kt` | Screen geometry and context coordinate discipline; no new copied code or autonomous action change. |
| [Bob](https://github.com/Bndrwe/bob) | MIT, `95f4571`, `examples/threejs_scene.pipe`, mesh/scene reference | GLB interchange and procedural composition; no desktop runtime or executable scripts. |
| [Joyride](https://github.com/fundotinc/joyride) | repository MIT; `a4afc71`, `app/src/main/java/inc/fun/joyride/art/UnwrapRenderer.java` file Apache-2.0 | GL thread resource ownership, avoid mesh creation on gestures; no copied code. |
| [HeyTappy](https://github.com/adityapeela/heytappy) | `c94c1f3`, no verified repository license, README path unavailable | No reuse or attribution of functionality. |
| [TryWani](https://github.com/TryWani/trywani) | MIT, `8699544`, README voice/screen agent and approval flow | Reference for voice-first entry and user review ideas; no copied code or new accessibility permissions. |
| [SceneView](https://github.com/SceneView/sceneview-android) | Apache-2.0, `2bba82a`, README and Android Compose model example | Considered; direct Filament avoids redundant Compose/rendering dependency for current Expo module. |
| [Filament](https://github.com/google/filament) | Apache-2.0, `e617d5e`, Renderer Java/API; Maven 1.82.0 AAR initially inspected; runtime re-pinned to 1.75.0 after verified Kotlin metadata incompatibility | Actual runtime dependency (Filament/android and gltfio/android), project license included. |
| [Three.js](https://github.com/mrdoob/three.js) | MIT, `6f694ad`, `src/geometries/TorusGeometry.js` | Parameterized indexed surface API; no web engine shipped. |
| [Babylon.js](https://github.com/BabylonJS/Babylon.js) | Apache-2.0, `3f3262c`, `packages/dev/core/src/Animations/animatable.core.ts` | Animation and material lifecycle reference; no second engine shipped. |
| [Khronos glTF](https://github.com/KhronosGroup/glTF) | mixed, `748284c`, `specification/2.0/Specification.adoc` CC-BY-4.0 | Actual file-format spec and test-only official validator; no executable model scripts. |
| [Khronos sample assets](https://github.com/KhronosGroup/glTF-Sample-Assets) | per asset, `6927e3f`, Models/Box/README.md (Cesium, CC-BY-4.0) | Cesium Box/BoxTextured test only; separately attributed Khronos Orientation Test (CC BY 4.0) bundled as the 48 KB offline rotation-axes catalog. No assumption that all other sample assets are commercially usable. |

Public reference inspection is not evidence of identical functionality or licensing across all files. No live third-party subscription, commercial remote catalog, proprietary render engine, or third-party app was used to claim an Android capability.
