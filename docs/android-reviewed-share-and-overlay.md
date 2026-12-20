# Android reviewed app handoffs and floating shortcut

## Share text with an app

In **This Phone → Home → Share text with an app**, choose an eligible app and type or paste a short, single-line phrase (up to 480 UTF-16 units). Select **Review text handoff**, compare the exact package name and phrase, and use **Hand text to app** only if intended. The picker shows Android's eligible text/plain activities; installing a similarly named app does not automatically select it. The native picker, reviewed text and receipt are only for this interaction; they are not sent to AI or saved by Arrow.

The explicit Android ACTION_SEND hands text to the exact selected activity immediately. The recipient app controls what it does next, including whether it shows a draft, remembers text, or transmits it. Arrow does not choose a contact, put anything on the clipboard, grant file access, press Send, inspect the recipient, or assert completion. It does not act from a model plan. Android's accepting startActivity is the only receipt. Loss of focus, expiry, cancellation, component/version change and changed content revoke the one-use review. Android apps without an enabled text/plain receiver will not appear; Cross-profile chooser behavior is not supported.

## Floating shortcut (optional Android build)

The separate **Shortcut Overlay** build uses the existing app ID. It is an alternative to Standard/Nano, not something to install beside them. Standard/Nano do not request overlay permission or register the service. Build the additional profile with `ARROW_ENABLE_ASSISTANT_OVERLAY=1` set at Expo prebuild. The plugin adds the app-overlay and special-use foreground service declarations; it does not turn on any permission.

In **This Phone → Settings → Floating shortcut**, first use **Open Android overlay settings** and grant the Android permission for Arrow. Android may show a list; choose Arrow there. Return to Arrow and explicitly tap **Start floating shortcut**. The small control appears at the right edge only when Arrow is no longer visible. Drag to reposition it. Tap to expand or collapse the menu. Ask, Control, Draw and Explain reopen the corresponding Arrow tool and end the session. The menu never starts dictation, sends a prompt or launches another app. Choose Stop or long-press the handle to dismiss it. Also stop in the Settings panel, Android's active apps UI, or the ongoing notification if the system displays it (some Android versions hide that notification from the drawer when notifications are off). Turn the permission off from Android whenever you want.

The service keeps no screen data and has no mic, network or touch-injection path. It accepts no overlay text or external gestures, uses no Accessibility or system-window type, and handles taps only inside its own visible nonfocusable control. It removes the window on expiry (10 minutes maximum), screen-off/lock, task removal, permission revocation, or failed window creation; it does not restart on boot or process death. Android can suppress application overlays on protected screens; Arrow does not try to identify every third-party dialog and does not circumvent suppression. OEM background-launch and overlay behavior can differ. This is a sideload build test feature; Google Play's special-use review is not implied.

Test on Android: without permission, no start; returning from permission settings, no automatic start; with consent, temporarily show over a benign user-owned app; never show on the lockscreen; tap opens only Arrow; repeat with long press, in-app Stop, and permission revoke. Verify the Standard/Nano manifests contain no service/permission. Developer policy checks: `bash phone-guide/tests/voice-launch/run.sh` and `node --test mobile/tests/overlay-manifest.test.mjs` with mobile dependencies installed.

## Highlight Pair new device once

On Android 13 or later in the Overlay build, allow display over other apps and keep the floating shortcut stopped. Enable the optional Bluetooth inspector in Android Accessibility settings. In **Bluetooth Settings Inspector**, select **Inspect and highlight once**. The usual inspection and the workflow planner continue to run without a highlight.

On a supported Settings screen, Arrow requests a non-interactive outline for up to three seconds around one enabled, clickable **Pair new device** row. Android may suppress it. The outline uses the inspected bounds, ignores touches, and clears on layout changes, focus loss, rotation, lock, interruption or expiry. A short window check uses metadata only. Arrow never selects the row or pairs a device. Returning to Arrow shows the recorded diagram even when the OS hid the outline.

On hardware, check portrait and landscape placement, switch apps while the outline appears, and revoke overlay access. Confirm that ordinary inspection still works without an outline and that the highlight option stays hidden in Standard and Nano.

## Arrow Island

In Chat, a compact activity pill replaces the top brand during dictation, speech processing, read-aloud and streamed replies. Tap to expand and finish dictation or stop the current activity. Completion and failure feedback clears automatically. The five bars use the existing on-device recognition level and stay stationary under reduced motion. No message or transcript appears in the pill. This in-app view needs no overlay permission.

For the optional top shortcut on other apps, use **This Phone → Settings → Floating shortcut → Open Android overlay settings** in the Overlay build. Allow Arrow, return, select **Start Arrow Island** and leave Arrow. The countdown measures time left in the ten-minute shortcut session. Tap for Ask, Control, Draw or Explain. Tap again to fold, or choose Stop. Long pressing the pill also stops the session. The menu normally folds after eight seconds and respects the Android accessibility timeout. The draggable shortcut remains a separate alternative.

The top shortcut uses an Android application overlay below the status bar. Android determines its placement on cutout devices and can suppress it on protected screens. It hides when Arrow returns and stops at lock, revocation or expiry. It never listens in the background. The [iOS example](https://github.com/JuanQuenga/skydive-ios/blob/main/Examples/SkydiveActivity/SkydiveWidget.swift) informed the compact and expanded states. Arrow uses its own rendering and activity data.

For device validation, check the countdown and touch targets on a cutout phone in both orientations. Exercise all four destinations, lock, permission revocation and Stop. The emulator consent flow checks the disabled controls before permission and leaves access off.
