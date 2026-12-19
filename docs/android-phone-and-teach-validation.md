# Android phone actions and teaching verification

This is one post-packaging checklist for the integrated Arrow mobile application.
It does not require PC pairing, developer tools on the handset, or an internet
connection for the camera/app handoffs and bundled lessons. Live lesson
generation separately requires a configured compatible text provider. Never
use accounts, messages, private screens, or personal documents as fixtures.

| Area | Device acceptance checks |
| --- | --- |
| Phone actions | In **This Phone → Home**, open the Phone Commands panel. Tap **Speak command**, say “open camera” (or “camera kholo”), check the recognized text and destination, and confirm. Android opens the actual camera without capturing anything. Repeat with a cancellation and verify the camera stays closed. |
| App selection | Choose an innocuous installed app in the native picker, which shows both display name and package. Preview and confirm its launch. From Arrow, explicitly preview the selected app's App info. Only the corresponding Android screen should open; Arrow must not change permissions or settings. |
| Reviewed YouTube search | Prepare a benign search and edit the words. Cancel one review; nothing should open. Approve the other, check the official app and exact query, and verify the expected results screen if the installed app supports the link. An unsupported handler must return unavailable with no browser fallback. |
| Foreground and one-use | Preview a destination, then switch away or wait for expiry. The stale approval must not dispatch an intent. Double activation may open at most one activity. Repeat after revoking microphone access and verify typed commands still work. |
| Drawing | In **Skills → Teaching Whiteboard**, open a bundled lesson while offline. At the start the future marks are hidden; step play progressively draws them; seek/replay restores the same scene for the same position. Try small and large layouts and Reduce Motion. |
| Interactive board | Change steps, interrupt and replay. Annotate in the board, undo/clear as available, and verify lesson playback and your ink remain distinct. Check that screen-reader labels identify controls and that lesson text is available when muted. |
| Narration | On a device with matching offline voice data, start a narrated lesson, pause/interrupt, seek to another step, and background Arrow mid-utterance. Check that audio, captions and drawing stop together and outdated native callbacks never advance the new step. Missing local voices should leave captions and manual playback usable. |
| AI lesson request | Select and review a configured provider plus a non-sensitive topic before submitting. Verify the returned board can be played and does not dispatch actions. Test cancel, unavailable provider and invalid plans; do not fall back silently or send screen, memory, attachments or voice data. |

A packaged APK, synthetic tests, and an installed physical test are three
different evidentiary steps. Record app revision, variant, Android/OEM, locale,
and provider in the device note, but never store credentials or transcripts
from private sessions.
