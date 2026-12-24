# Real Android launch destinations

Arrow's local command UI uses public Android activities on **this phone**; the paired-PC engine is not in this path. Android receiving an intent is a handoff, not proof of arrival, a photograph, a recorded video, or a completed setting change.

| User's choice | Opened after review and separate confirmation | What stays under user control |
|---|---|---|
| Camera / video camera | Foreground system camera in still / video mode, if supported | User must press the shutter/record button in Camera. Arrow gets no image, sound or preview. |
| Choose an app | Locally pick a home-screen entry with name and package (search available), then open that exact launcher | Picking never launches anything. Only the selected entry crosses Arrow's native bridge. |
| App info for the selected app | System App info for that package | No setting, permission, installation or uninstallation is changed. |
| Settings | Main system settings | No changes. |
| YouTube search | The installed YouTube app receives a reviewed search phrase on its HTTPS search-results page | User chooses any video. Arrow does not request playback. YouTube may save searches or show previews under its own settings. |
| YouTube / Calculator | Explicit launcher from the pre-existing shortlist, if unique and installed | Names alone do not trigger a deep link or an action in the other app. |

The app picker queries Android's ordinary MAIN/LAUNCHER activities on demand, not installed-package inventory. It does not use QUERY_ALL_PACKAGES, other users' profiles, arbitrary URLs, shell commands, arbitrary class names or external gesture APIs. Only the last selected entry is kept, in process memory, with a generated identifier rather than an executable package string. Clearing Arrow's activity/module drops the selection. OEMs and managed profiles may hide destinations.

Each confirmation is bound to one currently focused Arrow Activity, the exact resolved component, package install/update metadata, preview time and a fresh single-use token. A new preview, focus loss, cancel, returning after 15 seconds or changed resolution invalidates the handoff. Android may deny the launch, and unsupported/non-unique special camera/settings destinations fail closed. No new Android permission is requested by this change. The live provider and the voice recognition callback cannot invoke the launcher directly.

Native policy checks: `bash phone-guide/tests/voice-launch/run.sh`. An installed-device check should confirm: speech → review (not a launch) → explicit Open → real camera opens but no photo; switch away during preview → no launch; picker Cancel → no launch; selected app opens only after confirmation; App info shows that exact app. Hardware voice recognition, OEM camera behavior and launcher availability remain separate from passing compilation or fixture tests.

The system camera destination must be enabled, exported and a preinstalled/updated system handler. Arrow prefers the Android-resolved handler if several system handlers are installed, and stops when that choice can't be established; it does not silently fall back to a photo-capture-for-result intent. A separately installed camera can still be opened as the user's chosen **app**; that route does not promise a particular viewfinder mode. Last chosen entries must be reselected after app updates or reinstalls. The picker shows package IDs on a separate left-to-right line because display labels alone are not evidence of publisher identity.

Platform references: [Android camera common intents](https://developer.android.com/guide/components/intents-common#CameraStill), [Android package visibility declarations](https://developer.android.com/training/package-visibility/declaring).


## Reviewed YouTube search

An exact search command prepares one 1–100 UTF-16-unit phrase with no control/format characters. Native code encodes it as the **only** query parameter on `https://www.youtube.com/results` and returns the exact phrase for review. Preview talks to Android's local package manager, not YouTube. Only a separate confirmation dispatches that same search. There is no browser fallback, video ID, autoplay, sign-in or click automation. Search history, recommendations and inline previews are under YouTube's own settings. Arrow does not inspect the results.

This is stricter than a bare launcher shortcut: before both preview and dispatch, Arrow checks the package name and every current signing certificate against the three fingerprints published for `com.google.android.youtube` in [YouTube's Digital Asset Links](https://www.youtube.com/.well-known/assetlinks.json) (verified December 19, 2026). Unknown signing identities, apps that don't expose a matching search-results route and ambiguous destinations fail closed. No network call or runtime pin refresh is required by Arrow. If YouTube rotates its signing credentials, compare its official statement and explicitly update this allowlist before support resumes.

## Chrome and WhatsApp from voice

In **Open phone commands**, type or dictate “Chrome mein Delhi ka weather search karo”, “Search Chrome for Delhi weather” or “क्रोम में दिल्ली का मौसम सर्च करो”. A hands-free request also opens this local editor. Review the command, correct the terms, preview the Chrome search and approve the exact query. The reviewed workflow planner also accepts a `chrome_search` step.

Arrow builds a single HTTPS Google Search query locally. Only an eligible preinstalled or updated system Chrome (`com.android.chrome`) can receive it. Google and Chrome may retain the terms. Arrow reports an Android handoff. Check that results loaded yourself. On devices with a separately installed Chrome, the shortcut can be unavailable.

For an editable WhatsApp draft, try “WhatsApp mein Rahul ko message draft karo ki main late hoon” or “Draft a WhatsApp message to Rahul saying I am late”. Choose WhatsApp (`com.whatsapp`) in the Android text picker. Check the app identity and exact text before approving. The contact name stays in Arrow as a reminder. Select the intended contact and confirm sending yourself in WhatsApp. The share receiver controls how it handles text once handed over. This path requires no contacts permission and does not support WhatsApp Business or automated sending.

“YouTube kholo aur electric cars search karo” prepares a reviewed YouTube search. “Back camera kholo” and “Front camera se meri photo lo” open local media review through hands-free commands. Use the visible camera controls for capture.

## Buddy voice launch on the overlay build

For apps outside Buddy’s existing commands, tap Buddy and say “Open Reddit” or “Notion kholo” using the app’s home-screen name. Buddy checks visible launcher entries locally. It ignores case, punctuation and spaces when comparing names. Partial names, multiple matches and restricted destinations cannot launch. No app inventory goes to the planner.

Check the displayed label and package. Tap the text within 12 seconds to approve once, or tap the face to cancel. Buddy rechecks the launcher component, label, package, UID and update time before opening. The approval covers opening that app only. This turn ends after launch, so tap Buddy again to speak. With verification enabled Buddy checks the foreground package twice. Otherwise the result stays unverified.

On a phone, also try cancelling while the lookup is running, letting the preview expire, and requesting an absent app. Check that each leaves the foreground app unchanged. The emulator fixture exercises resolution and intent construction separately from speech recognition and the overlay tap.
