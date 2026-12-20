# Phone Agent and photo review

## Try a local run

Use the ARM64 Overlay test build on Android 13 or later. In **This Phone → Home → Open Phone Agent**, read the disclosure. If you choose to proceed, grant display-over-apps access and enable **Arrow Phone Agent** in Android Accessibility. This is a separate service from the Bluetooth inspector. Stop the floating shortcut or Arrow Island first. You can disable both permissions in Android Settings afterwards.

Choose one trusted installed app. Review an empty plan to discover controls or add up to six steps. Tap labels must match the displayed label. Search only fills an empty, recognized search field. The recipient might send a search query to its server immediately. Never enter credentials, personal data or payment details.

The initial plan review expires after 30 seconds. The panel lasts up to three minutes. Move it between screen edges to see the target. Review each action, then approve once within 12 seconds. Arrow rescans before dispatch. Rescan cannot repeat an action. After uncertain results, check what happened first. Stop ends future steps and cannot undo previous actions.

A successful check means Arrow observed the requested field value, a directional scroll, a state toggle or a changed screen after a tap. A changed screen does not prove that a remote operation succeeded. Unlabeled or duplicate targets, complex layouts, protected fields and unsupported screens may be unavailable. System apps and known sensitive destinations are excluded. Filtering by labels and package names cannot identify every sensitive app or operation. Choose only trusted apps and check the actual target before confirming. Screen data stays in memory on the device.

## Camera and photos

Android 10 and later support **Home → Open camera and photos**. Use Android's camera shutter or choose a single image. Review a re-encoded JPEG with a maximum side of 2048 pixels. Confirm saving to Pictures/Arrow or handing a copy to the Android share sheet. Arrow reads back a saved file before publishing it. The recipient controls any further use. Canceling a review does not delete copies held by another app.

## Test evidence boundaries

The emulator workflow builds a separate permission-free Arrow Library app. Its instrumentation uses Android UiAutomation on that disposable device to exercise Arrow's scanner, action dispatch and verification for **Browse books → Search for Moon → Scroll forward**. The fixture driver is added only to the emulator build. It does not enable accessibility or grant overlay permission. To repeat manually, install only Arrow-Library-QA.apk from the emulator artifacts beside the matching ARM64 Overlay build, then select Arrow Library. Use the exact tap label “Browse books”, search words “Moon” and Scroll forward. Also test leaving the chosen app, expiry, lock, cancellation, camera denial, image selection and canceled sharing. Physical-device verification is separate.
