# Universal 3D geometry and assets

Each semantic node becomes an unscaled transform parent and a mesh child named
`#mesh:<id>`. Dimension changes therefore do not stretch the positions of
descendants. Editing colors creates a separate material, not a second copy of
the same vertex buffers. IDs remain stable across repeated shapes.

## Geometry

Original procedural indexed meshes: box, sphere, capped cylinder, cone,
torus, tube, pyramid, capsule, saddle, elbow, helical spring, gear, airfoil
thin orbit ring, X-aligned faired body and a closed half-collar with a real insulating gap. Three LODs, normals, UV seams and index winding are
checked for every shape. All shapes use a unit bounding box and Y-up. Axial
parts use the Y axis; airfoils have an X chord and a tapered tip at +Z.
A spring can carry 1–200 actual continuous winding turns, using adaptive tube subdivisions within 8192 vertices, not a metadata-only turn count. No other shape accepts this parameter. Optional paint, alloy, copper, rubber, glass and matte presets set standard glTF metallic/roughness factors; the former default is retained for old data. Glass is a smooth surface, not an optical refraction simulation. The shared CPU geometry cache is capped at 3 MiB. This is a reusable subset,
not arbitrary CAD, custom scripts, boolean solids, or an engineering solver.

## Local imports and bundled catalog

The Android document picker reads only the document selected in local Files or
Downloads; there is no directory access, persistent URI grant, network
downloader, or path argument from JavaScript. Select **Import GLB / glTF** to
view actual native geometry. Imports are limited to 8 MiB per file, single
scene, bounded node depths, indexed triangle meshes, material factors and
embedded PNG PBR textures or the palette-tile KTX2 profile below. JSON glTF must contain exactly one
base64-embedded binary buffer. GLB uses its own binary chunk. Displayed
instances are capped at one million triangles. Normals, position extrema,
accessor ranges, index values, graph transforms and freshness of the cached
content are verified. Large, unsupported and malformed files get rejected
rather than silently replaced with a cube.

Accepted PNGs are non-interlaced, 8-bit, up to 2048×2048 with <=4,194,304 total
pixels per file. CRCs, dimensions, palette, decompressed row lengths, filter
values, zlib termination and decoded palette indices are checked off the UI
thread before native upload. Base color, normal, metallic/roughness, emissive
and occlusion maps support the first UV set. JPEG, general KTX2/ETC1S/UASTC textures, morphs,
Draco, external image/buffer URLs, unevaluated extensions and arbitrary shader
code are not supported by this import gate. The only accepted extension is **KHR_texture_basisu** (both used and required), for embedded 2D engineering color maps: 4–1024 pixels per side in multiples of four, one mip, opaque sRGB, UASTC solid-color mode 8 (one color per 4×4 tile), no supercompression. Each block, descriptor, optional metadata, offset, padding and size is checked before Filament. The original compressed texture goes through the [Filament 1.75 KTX2 provider](https://github.com/google/filament/blob/v1.75.0/libs/gltfio/src/Ktx2Provider.cpp); only base color and emissive use with an explicit non-mip sampler are allowed. The validator is intentionally not a general compressed texture parser. Run `python3 qa/universal-3d/check_ktx_palette.py` with Khronos KTX-Software 4.4.2 on PATH to independently verify exact RGBA and ETC2 transcoding, not phone GPU behavior. Bounded LINEAR rotation clips are retained. One common-root skin with at most 64 unique joints and four float32 influences per vertex can be imported; joint indices, normalized weights, affine/invertible inverse bind matrices, rigid ancestors, vertex/work budgets and identity mesh attachment are checked. This is not general rig editing, VEC3 scale/translation tracks or morph-target animation.

Assets are canonicalized to self-contained GLB and stored by SHA-256 under
app-private no-backup storage. The LRU cache is capped at 12 files or 24 MiB.
Opening a cached asset verifies its hash and checks it again before rendering.
Clearing the cache does not delete originals in Files or saved editable Arrow
projects. Imported assets do not automatically become AI prompts, editable
procedural scenes, or uploaded media.

The optional offline **Rotation axes** model demonstrates matrix/quaternion
orientations. It has 13 meshes and 524 triangles. Its embedded buffer glTF is
47,993 bytes, SHA-256
`e03c667bb6c00f44d3172d5219adb3e406c4428fa5aaf275e8b45e6589795427`.
It is a container-only adaptation of [Khronos Orientation Test](https://github.com/KhronosGroup/glTF-Sample-Assets/tree/6927e3f720516e33929f0361d564a2c075f4b3d2/Models/OrientationTest),
credited upstream to Khronos, CC BY 4.0. The original geometry/materials are
unmodified. The packaged notice includes the source, license and original hash.

The **Two-joint ribbon** is a playable skeletal-reference asset repacked from the Khronos [Simple Skin](https://github.com/KhronosGroup/glTF-Sample-Assets/tree/6927e3f720516e33929f0361d564a2c075f4b3d2/Models/SimpleSkin) sample by Marco Hutter (2017), CC0-1.0. Its source embedded-glTF SHA-256 is `7d0c3f48d0510d101269cb4fdd3ee035eaada0e04809a0899e0b4cfe8c38e68f`. The Android catalog version is 3,332 bytes, SHA-256 `ab50835c678af3c6eb4335ba0a50d462300ee198fe307dbf886e74d6a2501ff9`. It combines four payloads into one, separates vertex views, normalizes rounded rotation quaternions and adds planar normals and a material. Both catalog IDs are closed constants, not downloadable URLs. In Blender 4.3.2 the imported skinned mesh actually bends (two bones, one clip, frame 28 max vertex displacement 1.58 scene units at the default 24 fps); this verifies asset content, not Android playback.

## Export and evidence

The native GLB writer generates self-contained glTF 2.0 triangle geometry,
PBR base colors and opacity, hierarchical rigid transforms, shared indexed
meshes and supported single-axis rotation clips. Multi-axis spin, lessons,
captions, bookmarks, and UI state are not baked into portable GLB animation.
Use editable scene JSON to retain application-specific data.

`UniversalGeometrySelfTest` exercises 48 shape/profile pairs (40,370 total
triangles), 21 additional LOD/turn-count combinations including 200 turns, normals, bounds, UVs, invalid hierarchy and geometry budgets. The 16 showcase exports round-trip through the actual guard and re-open in an independent Blender importer; neither proves Android frames.
The export fixture is independently parsed by the pinned Khronos validator
2.0.0-dev.3.10: zero errors, zero warnings. `UniversalAssetGuardSelfTest`
independently reads the generated bytes, validates the real bundled catalog,
and covers external URI rejection, nested or malformed JSON, bad indices,
PNG integrity/size checks and non-finite geometry. As additional local
interoperability checks, Khronos/Cesium Box and BoxTextured imports succeeded;
neither asset nor its logo is distributed in Arrow. Host checks do not
establish emulator or phone file-picker behavior, visual quality or GPU FPS.

## Reference and rights notes

- [Khronos glTF 2.0 data specification](https://github.com/KhronosGroup/glTF/tree/main/specification/2.0): format reference for buffers, accessors, materials, transforms, rotations and GLB headers; no specification prose or source copied.
- [Three.js LatheGeometry](https://github.com/mrdoob/three.js/blob/dev/src/geometries/LatheGeometry.js): reviewed for architectural comparison only; all Java mesh generators here are original implementations. No three.js runtime is embedded.
- [Poly Haven](https://polyhaven.com/license): CC0 asset policy is separate from service/API terms. No remote catalog or files copied.
- Khronos sample licenses vary per model. The optional axes and skinning examples each have a bundled notice. No other external assets or network endpoints are added by this system.
