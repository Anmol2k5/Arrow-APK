# Universal 3D engine — integration contract

Baseline: `feature/voice-3d-scenes` at `9a27e9f6e7a2098620b57c1d2f03d67bf09ed707`.
New branch: `feature/arrow-universal-3d`. Main, Brain, device and voice branches remain independent.

## Architecture
- **Declarative v1:** typed scene with stable IDs, bounded finite local translation/rotation, per-node geometry dimensions, color/opacity, visible state, optional angular velocity and lesson captions/targets. Parent pose composes translation/rotation; parent size does not distort child transforms. No code, model URLs, credentials, filesystem paths or external scene references. JS validation before bridging; independent native GLB/geometry validation before rendering.
- **Native renderer:** direct pinned Filament/gltfio (no WebView or desktop process) and existing native software fallback. A renderer view receives each validated JSON/asset ID once and receives only small state updates; touch, orbit, rendering, animation and picking stay native. Surface lifecycle controls GPU ownership. GPU and software statuses are distinct and mean a presented frame, not mere initialization.
- **Geometry/assets:** indexed unit mesh generators, normals/UV, mesh reuse, bounded levels; local GLB produced from the same scene consumed by rendering. Separately vetted local static assets with opaque cache IDs. No arbitrary network URLs, no bundled commercial assets.
- **UI/voice:** direct existing Buddy route, one foreground scene owner, small status, native 3D viewport, captions, minimal controls, explicit bounded voice follow-ups and emergency Stop. Legacy renderer and Sketch Studio remain. Named scene shelf and optional recovery file in separate Android no-backup app-private AtomicFile, explicit local SAF import/export.
- **AI:** legitimate existing account integration, short-lived provider-specific foreground consent only. Offline known scenes and composed source/load procedural scenes require no remote model or user approval. Unknown generation uses schema-constrained scene requests; model replies never run code. Scene editing preserves previous valid frame/history. Separate screen context permission; title-only context is explicitly disclosed. Live sign-in/provider entitlement and real account output are not assumed.
- **Teaching:** eight schematic local lessons (civil airliner, civil turbofan, electrical transformer, AI transformer, solar, four-stroke, heart, motor) with pedagogical captions, named parts, deterministic mathematics when applicable, real TTS completion and manual fallback when unavailable. No claim that illustration is an engineering fluid/structural model or real-time video understanding.

## Ownership
1. Native graphics: drawing-board module, Filament/native renderer, camera/materials and exports.
2. AI planner: v1 validation, planning, safe provider consent, procedural composition, transactional edits.
3. Geometry/assets: unit meshes, GLB codec/validation/local asset storage, license evidence.
4. Voice/Buddy: direct requests, bounded local dictation, cancellation and lifecycle.
5. Teaching: local educational scenes, context matching, motion and mathematical tests.
6. QA: baseline, automated and native-emulator smoke, signed APK/ABI checks, fixture isolation.
Orchestrator: shared contracts, canvas entry point, storage, connections, integration and final verification.

## Privacy and limitations
No additional capture of screen, sound, passwords, payment or other protected windows. Any cross-app presentation must be OS-managed and user-started with stop/dismiss; do not attach a privileged surface to arbitrary windows. Local static GLB subset is not a universal DCC importer; unsupported asset extensions must be rejected. Live AI, real-phone performance and permissions need independent device/provider testing. The feature is not considered fully complete from successful compilation.
