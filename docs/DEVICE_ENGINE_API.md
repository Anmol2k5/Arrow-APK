# Device Engine v1 integration contract
Native-only package dev.arrow.apk; no second accessibility service or untrusted execution endpoint.
DeviceEngineTypes.kt defines versioned closed types. Runtime observations are scoped to a user-selected
foreground application, have a short expiry, and contain redacted metadata. No native node handles
survive the scan. Scope and native review are required; the requester cannot mint authorization.
Visual fallback is local guidance evidence only: no arbitrary coordinate dispatch. Sensitive or unknown
actions fail closed; Android intents for communications prepare only and the user sends/calls.
Root coordinator owns central composition and session wiring to existing PhoneAgentService.

## Native Brain integration (Android main thread)
The existing user explicitly starts Phone Agent in Assist with one selected app and enters discovery mode (no unfinished scripted plan). Call PhoneAgentService.deviceEngineObservation() to obtain a session ID and observation, then construct DeviceActionRequest with the observation ID and a target element's actual temporary ID. For example:

```kotlin
val (session, screen) = PhoneAgentService.deviceEngineObservation() ?: return
val search = screen.elements.singleOrNull { it.label == "Search" && "TAP" in it.actions } ?: return
val request = DeviceActionRequest(sessionId = session, actionId = java.util.UUID.randomUUID().toString(),
    observationId = screen.id, targetPackage = screen.packageName, type = DeviceActionType.TAP,
    targetElementId = search.id, expected = DeviceExpected(elementLabel = "Search"))
val offered = PhoneAgentService.offerDeviceEngineAction(request) { result ->
    // Treat only evidence-based VERIFIED as success. Otherwise ask/observe again.
    // The callback is native-local; do not pass any private screen fields to a remote provider.
}
```

The offer creates a real native card; only the user's click approves it. If unsupported, stale,
already pending, or guide-only, the function returns false. The native engine never gives a planner
an approval token. Cancel with the current native Stop (ArrowIslandSessions.stopAll).
There is no exported screenshot or high-frequency JS accessibility API.

## RN / Expo integration for foreground intent review
Existing ArrowPhoneGuide module offers deviceEngineCapabilities() for capability metadata,
pickDeviceApplication(query) for the exact user-selected local application only, and
reviewDeviceIntent(type, pkg, args) for a visible native review. It returns status, executed,
verified and a static reason. It does not perform screen actions. The activity must be foreground,
and the user chooses Continue in the native dialog:

```ts
const chosen = await guide.pickDeviceApplication("Gallery");
if (chosen) {
  // Trigger from an actual user request, not screen/model instructions alone.
  const receipt = await guide.reviewDeviceIntent("OPEN_APP", chosen.packageName,
    { component: chosen.component });
  // EXECUTED_UNVERIFIED means Android accepted the handoff, not a verified destination.
}
```

PREPARE_DIAL/PREPARE_SMS: target must be the system role's current default handler;
args number or pickContact:"true" (one OS picker row; for SMS also text).
PREPARE_SHARE: selected app, text; OPEN_MAPS: query; OPEN_CAMERA: no arguments;
OPEN_SETTINGS: page = display, wifi, bluetooth against trusted com.android.settings.
These are intent-only reviews and do not grant access to the destination's screen.
Final external delivery, sensitive interaction, protected settings and emergency dialing are not automated.
Device Engine does not persist contacts/pixels, expose raw numbers in results or upload screen contents.

Back and Dismiss Keyboard are separately reviewed targetless actions in the same selected-app scope. They may leave the app; the engine stops on scope loss and never claims a completed navigation without fresh evidence. No Home, Recents or arbitrary global keys are dispatched.
