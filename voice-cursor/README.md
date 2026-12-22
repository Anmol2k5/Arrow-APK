# Arrow Voice Cursor (Android 13+ test companion)

The companion runs independently of Arrow and its update server. Build with
JDK 17, Android platform 35 and build tools 35.0.1 using
`ANDROID_HOME=/path/to/sdk bash voice-cursor/build.sh`. The test workflow
generates a fresh debug signer on each run. A new test build may require
uninstalling the old companion. Do not uninstall the main app.

1. Open Arrow Voice Cursor from the launcher or Arrow → Tools → Voice cursor.
2. Read the disclosure. Enable **Arrow Voice Cursor** in Accessibility if you
   agree to cross-app gesture access. Leave the Bluetooth inspector alone.
3. Tap Start, grant microphone access, then tap Start again. The recognizer
   needs on-device English (India). Android may restrict sideloaded accessibility
   services, overlays or speech on some devices.
4. Practice in a harmless app. Say one command per pause. Try “open calculator”,
   “center”, “down a lot”, “left”, “up a little”, “click”, then “confirm”.
   Check that the intended button was pressed. Try “long press” then “cancel”.
   Test “scroll down”, “scroll up”, “back” and “home”. Say “stop” or tap Stop.
5. Confirm that locking the phone, rotating it or reaching two minutes ends
   the session. Disable the service in Accessibility when no longer needed.

The arrow tip marks the tap position. “Click a pic” requests a tap at the
current position. First open the camera and move the tip over its shutter.
The app does not locate buttons, read text, obtain screenshots or have internet
permission. An app can change what is under the pointer. Other voices or
media can issue commands. Avoid passwords, payments and sensitive screens.
A tap needs a separate “confirm” within eight seconds and a window change
cancels the pending tap. Navigation and app launches take effect immediately.
