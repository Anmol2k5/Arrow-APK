# Production validation boundary
## Local and independent
- TypeScript app and native SDK36 + actual pinned Filament/gltfio classes compiled in specialist checks.
- 385 mobile, 65 packaging (after supported AVD mode test), 30 relay checks = 480 total host checks; full integrated regression script exited 0, and the new graphics-mode packaging gate separately passed. The latest compatible Voice Buddy reconciliation also passed Kotlin 2.2 policy (BuddyVoiceChoice, AgentBrain, DeviceBrain, UniversalSceneGrant), native wake/launch and rendered fixtures; exact integrated CI recomputes counts. Native JVM/policy and rendered component checks run separately.
- 48 procedural mesh/LOD combinations, 40,370 indexed triangle checks, 21 extreme winding/LOD cases, 88 guarded import checks. Independent Khronos glTF validator passed 25 ordinary GLBs (24 real scenes + 1 interop) and CC0 rig with zero errors/warnings; limited UASTC KTX2 fixture has two expected legacy MIME warnings and no errors, independent Khronos KTX round-trip validated all 256 reference pixels. Blender 4.3.2 reopened 24 host scene exports; CC0 rig deformed 1.5811 units in offline tool.
- Current production host component sequence uses real VoiceCanvas, simulated native bridges: aircraft, blue recolor, ambiguous engine refusal, selected engine inside, speed, narration, Stop rejecting late speech, preview/camera bookmark and save/reopen, composed unfamiliar pump. Native camera/bitmap requires Android test.
- Previous exact candidate ARM64 base/nano pass does not prove final integrated app. See progress for actual earlier failures. New CI checks release assembly and exact signer, 16-KiB executable segment fingerprints, native library ABI and manifest/bundle, checksum.
## Required Android acceptance
- Actual production APK version and SHA; all ARM64 profiles plus x86 AVD fresh install.
- Real native Filament textures (red/blue pixels, focus and orbit/projection, camera bookmarks, glTF import, rig deformation/pause, suspend/recreation), separate independent PNG decoder and native file readback; no software fallback counted as GPU.
- Guided Buddy in-app, installed-app route using synthetic recognized text; no microphone accuracy claim.
- Actual Android Files JSON/GLB/PNG; external exported file hashes and validated content; same-signer over-install keeps project, not equivalent to a physical prior-version upgrade.
- Existing Guide/Phone tests remain, no new autonomous action or screen permissions.
- Physical acceptance: qa/universal-3d/physical-device-acceptance.md. Live provider, real microphone, physical GPU/thermal/FPS, supported video-window card/OEM lifecycle and real prior-version upgrade remain manual verification until observed.
