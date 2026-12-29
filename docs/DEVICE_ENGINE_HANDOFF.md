# Device Engine handoff — feature/device-engine
Base commit: 22027f6be131ccb6a497369b989bbeba6f710e26. Final candidate commit/tree will be recorded from Git and the exact CI revision in the release/PR evidence; no release publication or integration-branch merge.

## Integration responsibilities
- DeviceEngineTypes.kt, DeviceEngine.kt: shared native contract/controller, existing user-selected Assist scope and precise one-action approval.
- DeviceScreenProjection.kt / DeviceScreenObservation.kt: safe immutable scoped page and fresh native target, static semantic names, local search text equality only.
- DeviceActionExecutor.kt: native semantic dispatch, no verification shortcuts.
- DeviceVisualContext.kt / DeviceVisualGuard.kt: one-shot local visual hypothesis, crop/scale/rotation/secure-window handling, no raw screenshot output.
- DeviceAppTools.kt / DeviceIntentReview.kt: launcher matching, native review, single-contact OS picker, intent-only handoff. No separate accessibility authority.
- DeviceActionVerifier.kt: outcome-specific evidence, bounded poll, explicit failure, no action dispatch.
- DeviceActionPolicy.kt: native expiry, exact ticket/freshness, one-consumption and stop gate.
- PhoneAgentService.kt / PhoneGuideModule.kt: existing service and foreground native review integration. No second service.
- scripts/ci/run-device-engine-tests.sh, mobile/tests/Device*, qa/catalog/CatalogCheck.kt, DeviceAppToolsCheck.java and ArrowRunner.java: host and AVD gates.

Read DEVICE_ENGINE_API.md for native Brain and Expo examples. The Brain provides structured proposals; it must not invoke the private approval path, export raw observations, trust screen text or bypass native policy. The existing visible selected-app service owns scope. End, lock/disconnect, pause/Stop and review expiry invalidate action authority. The native intent handoff has separate action-only authority and visible review. Supported actions and limitations are in DEVICE_ENGINE.md; individual agent notes and pinned reference licenses are in DEVICE_ENGINE_SOURCES.md.

## Testing and outstanding work
Local TypeScript/app/packaging/relay tests passed on starting checkout. New JVM and native tests plus exact ARM64/emulator build status documented in DEVICE_ENGINE_TESTS.md. Physical app compatibility, contacts picker behavior on OEM devices, microphone, real YouTube/WhatsApp workflows and true cross-app Brain integration remain unverified. Unsupported generic coordinate gestures and protected actions remain manual. Neither compile success nor an API return proves real goal completion.
