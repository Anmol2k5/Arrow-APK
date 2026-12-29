# Device Engine native safety gate

The service starts an in-memory session only after a native opt-in for one foreground package. A draft is not authority. Each supported screen action has a native preview, a random one-use review ticket, a distinct fresh accessibility observation, and a lease consumed immediately before dispatch. The gate does not sign in, call, send, share, click arbitrary coordinates, or let a model authorize actions. Dial/SMS/etc. can be handed off through the separate foreground Android review flow; final delivery remains with the user.

The review binds the exact request (including copied arguments), original observation, foreground package, window, screen fingerprint, display geometry, keyboard, and projected UI structure. Native observation IDs change on each sample. IDs are normalized only for comparison of the full structural tree; a snapshot can't approve itself. Changes and ambiguous or protected screens fail closed. The lease is short-lived, instance-/session-bound, and cannot be spent twice, even if a dispatch was uncertain. Stop invalidates staged tickets and leases without claiming to undo Android input already delivered. The executor must check the lease immediately before dispatch. Results require separate after-action evidence. Keep model-generated text and screen prose out of native approval callbacks. Do not expose the native grant or approval methods to JS or a provider.

Limits used by the gate: 180-second session, 24 dispatches, 12-second review age from the original observation, freshly observed state at most 5 seconds old, 3 seconds between approval and lease consumption, then the request deadline. A page-bound executor may enforce a shorter freshness window. Observe and compare under the same projection mode; projection does not transfer between windows or apps. Private details, user-entered text and tokens should not be logged.

## Source inspection (no reference code copied)

- [OpenPhoneUse, db3a107](https://github.com/joungminsung/OpenPhoneUse/blob/db3a107556b8fbf3dc346f7b54e5fce3e36dad07/app/src/main/java/com/phoneuse/agent/ConfirmPolicyGate.kt), [MIT](https://github.com/joungminsung/OpenPhoneUse/blob/db3a107556b8fbf3dc346f7b54e5fce3e36dad07/LICENSE). Its confirmation gate has switchable SEND/CHANGE categories and a model-originating authorization claim. Arrow deliberately does not adopt those exceptions.
- [closepaw, 75dae26](https://github.com/imoonkey/closepaw/blob/75dae2653f5a6b25d5df51ee7008b0f830de1536/app/src/main/kotlin/ai/closepaw/protocol/ApprovalTypes.kt), [Apache-2.0](https://github.com/imoonkey/closepaw/blob/75dae2653f5a6b25d5df51ee7008b0f830de1536/LICENSE). Its approval scope includes session and persistent app grants. Arrow's native session is volatile and explicitly does not replace exact step approval.

## Test scope

DeviceEngineSafetyTest exercises the production JVM policy, including expiry and rollback, stop at every stage, exact mutated request refusal, private-screen filtering, competing consumers, and replay. These tests do not prove production-package compatibility, gesture delivery, or Android lifecycle behavior; test those independently.
