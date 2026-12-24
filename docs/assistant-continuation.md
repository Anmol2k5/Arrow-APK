# Arrow Assistant continuation and acceptance checklist

This revision continues `codex/arrow-complete` from
`55510ba3852063ec37532717c8105e0f5f4dabe8`. That source already included
the published Phone Agent, media review and foreground Hey Arrow work.
It does not replace the APK with the old Device Engine Lab. Existing
package identity `com.arrowcompanion.apk` is unchanged. The build uses
the existing test-signing workflow; check the candidate's certificate
before trying an in-place update. Do not change keys to force an update.

## Feature matrix for this revision

| Area | Implemented path | Evidence and limits |
| --- | --- | --- |
| Local Hey Arrow | Overlay only, Android 13+. Three short user-enrolled pronunciations, native acoustic matching, encrypted features, sensitivity, visible microphone FGS notification, 30-minute session, Pause and Stop. No microphone upload or boot restart. | A generated speech corpus evaluates the production detector, not human accuracy. The wake notification is a user-visible handoff into Arrow; it does not open an app or silently start a second microphone. Android restrictions and lock state apply. |
| Conversation | Foreground hands-free Chat with a separate local phone-command path, supported Hindi/English/Hinglish command phrases, streamed spoken reply chunks, bounded follow-up, editable reviewed phone/media handoff and Stop. | React/native contracts and fixtures are not proof of OEM speech, hands-free background conversations, headset behavior or live model quality. Installed compatible voices/recognizers are needed. |
| Screen understanding | Reviewed Android semantic observations, optional selected-window/crop analysis, OCR and a conservative local raster-icon classifier. A visual match is only a hint, never an actionable coordinate. | The icon suite uses known externally authored rasterized icons, with unsupported shapes allowed to abstain. Buttons with custom rendering, protected windows or ambiguous content may be unavailable. No raw cross-app capture is sent to the planner. |
| Planning and recovery | Review the exact goal sent to a configured HTTPS relay, then edit its proposed plan. Native session uses actual fresh observations, blocks duplicated or stale actions, verifies plausible results and stops after uncertainty/deadline. | Product panel tested against fixture relay/native boundaries. No relay/API key or live model was needed for these checks. The model does not grant actions or run an unreviewed loop. |
| Phone actions | Guide mode leaves actions to the user. Assist offers reviewed, supported navigation, scroll and entry with freshness/target checks and Stop. Uses Android's supported OS handoffs for app and camera entry. | Third-party UI compatibility varies. No arbitrary autonomous clicking, credential entry, sensitive-setting changes, security-dialog bypass or message sending. No broad claims for third-party keyboard or provider behavior. |
| Camera and media | Android camera/picker handoff, private explicit preview and Cancel, verified media publication where supported, and system share sheet for recipient and send. | Opening the chooser is not a receipt for sending. Camera/picker behavior and the file on a real phone must be verified separately. |
| Arrow Island and safety | Overlay and notification show state without transcript, app text or other sensitive content. Settings includes Emergency Stop; native changes and the in-app stop event cancel live owners. | Overlay, mic and Accessibility permissions are separate opt-ins. No background sensitive screen or continuous remote audio stream. |
| Preserved product | Standalone streaming, drawing and teaching, OCR, foreground voice and Realtime, local assistant settings, optional desktop pairing, Base and Nano profiles. | Regression suites do not replace a matched physical PC pairing check, live providers or on-device Nano eligibility check. |

The general-purpose build is not a verified accessibility tool on Google Play.
It does not use AccessibilityService to autonomously initiate, plan and
execute arbitrary tasks. See [Google Play's AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491).
See [foreground microphone service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone)
for Android's while-in-use restrictions. Other project references and their
licenses are documented in [third-party notices](../THIRD_PARTY_NOTICES.md).

## Permission setup and one physical-device session

1. On an ARM64 test phone, confirm artifact commit, signed APK checksums,
   package identity and signer. Test clean install and, separately, update
   from the prior test APK without wiping settings. Base, Nano and Overlay
   share the package ID and are alternatives, not side-by-side installs.
2. Launch with airplane mode and no PC pairing. Try drawing, teaching,
   calculator, saved guides and the OCR selection flow; return to online mode
   before live relay or paired PC tests.
3. Install Overlay. Confirm wake, system overlay, and Phone Agent accessibility
   are off by default. Enable each voluntarily only when testing it. Confirm
   that denying any one allows unrelated app functions to keep working.
4. In Settings → Assistant controls → Set up Hey Arrow, grant microphone and
   notifications. Enroll three separate clean examples; start from the visible
   setup screen. Verify Android's microphone indicator and Stop notification.
   Try Hindi/English pronunciations, near matches, background noise, a headset,
   another app, screen off, and locked/unlocked behavior. Record false accepts,
   misses, elapsed wake time and battery separately; do not infer those from
   an emulator.
5. Open the wake notification, then start the reviewed foreground voice turn.
   Try “camera kholo”, “YouTube kholo”, a supported scroll request, a follow-up
   question and “Arrow ruk ja”. Try starting Realtime and PC push-to-talk
   separately. Verify there is only one microphone owner and that manual Stop
   does not re-arm wake.
6. With a configured relay, inspect what the goal review will transmit, run a
   reviewed search in a supported test app, and check the actual result rather
   than trusting text. Exercise duplicates, an unexpected dialog, an app
   switch, rotation, stale target and Stop. Try a password/payment screen
   without entering data; Arrow should refuse to treat it as an action target.
7. Import a screenshot you control; inspect its selected icon locally. Clear
   or replace the image and check the old hint disappears. Exercise a selected
   app window where Android permits it and a known protected window where it
   does not. Check that guidance never turns a visual hint into an automatic tap.
8. Open the camera/photo workflow. Cancel the preview, change selection, then
   save a harmless photo and open the resulting JPEG on the phone. Open the
   share sheet and cancel without sending. Verify that Stop clears pending
   review rather than committing or deleting media on the user's behalf.
9. From settings, overlay and its notification, interrupt a task while a
   result is pending; repeat during voice/network streaming. Confirm sound,
   screen actions and provider replies stop, then test normal restart with
   fresh consent. Confirm no retained raw recordings, screenshots, passwords
   or private text in the optional activity data.
10. Repeat the release smoke on Standard and, if AICore has an installed
    compatible model, Nano. Check a real configured relay and paired PC
    separately, with working credentials supplied on device and not in logs.
