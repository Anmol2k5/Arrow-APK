# Arrow Device Engine
Starting point: `22027f6be131ccb6a497369b989bbeba6f710e26` (v17 voice-first integration, exact HEAD fetched Dec 23). Branch: `feature/device-engine`. No changes to main, codex/arrow-complete, feature/agent-brain or feature/voice-buddy. No release publishing.

## Existing architecture and approach
The base already ships a native PhoneAgentService, guarded selected-app tree and accessibility tools, local OCR/icon guidance, approved action panel, explicit user-reviewed intent handoff, independent proof rules, app chooser, emergency Stop, and synthetic catalog instrumentation. It is not a blank project. Android permissions and supported build flavors remain the existing ones. No new AccessibilityService, wake system, model API, chat or second planner is introduced.

DeviceEngine uses that same service's native user-selected application and existing visible Assist panel. Its versioned immutable observation DTO never contains a raw node or private editable value. The projection has a bounded traversal, privacy filtering, semantic label vocabulary, process-local fingerprint, and per-observation handles, with Android-native fresh resolution. The new executor uses native node actions only; a review ticket is bound to the exact request, original and fresh observations, package/window, expiry, and cancellation. A successful Android dispatch is not a goal receipt. Existing AgentActionProof remains the stronger verifier for established reviewed plans; the independent DeviceActionVerifier handles the new native proposal seam. The previous bounded Auto search/scroll workflow is not expanded; its existing restrictions and separate review remain intact.

Separately, DeviceIntentReview allows a foreground Arrow Activity to present an exact native package/action/recipient/content review before preparing a launch, camera/settings/map page, SMS or dialer. OS contact picker selects one number; Arrow does not scan the address book or request broad contacts/phone permission. No message send, call, capture or settings change is automated. This intent scope cannot grant screen access to a protected app.

## Capability matrix
| Capability | State | Limit |
|---|---|---|
| Native observation, scope, revision, role/geometry, parent/child | Implemented | Android 13+, selected ordinary app only; ambiguous/protected, foreign, multi-window or inaccessible surfaces refuse. |
| Reviewed native tap, directional scroll, public search entry and reviewed Back/keyboard dismissal | Implemented | Unique policy-safe semantic controls; no blind input, sensitive fields or arbitrary coordinates. |
| Generic proposal seam + independent result verification | Implemented | Native on-device caller; visible approval, closed action vocabulary, bounded re-observation. Brain integration pending. |
| Local OCR, visual icon guide/crop, mapped candidate | Implemented | Android 14+ one-shot selected window, privacy filter, guide only; no raw image passed to Brain. |
| Dynamic launcher matching and native pick | Implemented | User chooses exact component, current profile only; no global inventory export. |
| Contact selection, intent review, dialer/SMS/share/map/camera/settings preparation | Implemented native handoff | OS picker and supported installed handlers; final sends/calls/manual actions are user-controlled. No contact DB access. |
| Action policy/Stop/expiry/dedup | Implemented | All new input paths gated. Existing Auto scope intentionally unchanged. |
| Long/double press, arbitrary gestures, arbitrary text, destructive operations, generic IME, Home/Recents | Unsupported in new engine | Fail closed or manual; no protected system access. |
| Unrestricted unfamiliar third-party apps, real YouTube channel/media workflows, WhatsApp recipient-specific draft | Pending physical/integration | No promises beyond specific supported intents and visible semantics. |

The native entry points and exact review boundaries are documented in DEVICE_ENGINE_API.md. The tests and handoff are updated as builds finish.
