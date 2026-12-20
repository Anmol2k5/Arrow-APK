# Local phone commands

On **This Phone → Home → Open phone commands**, tap **Speak command** or type a command. Speech uses Android's existing on-device recognizer on Android 13+ with an installed Hindi or English recognition model. Granting the microphone permission does **not** start recording: tap Speak again when ready. On other devices the text route still works. There is no cloud fallback or wake word.

- “Open camera” / “camera kholo” / “कैमरा खोलो”: open the photo viewfinder. “Open video camera” opens video mode. Neither captures media.
- “Open settings”, “open calculator”, “open YouTube”: preview the destination. Arrow reports unavailable when it cannot find a supported destination.
- “WiFi kholo”, “ब्लूटूथ खोलो”, “Open display settings” and “Open battery saver” open the matching page after approval. The inspector stays off for these commands.
- For “open Google Maps” or another launcher name, choose **Find** to filter the local app list. Pick a result, preview it and confirm the package. Cancel if the name matches several apps or the package looks wrong.
- Tap **Choose an installed app** and pick a launcher. Use its exact label or “open selected app”. No installed-app list is sent to a provider. If the chosen label conflicts with a built-in name, use “open selected app” explicitly.
- **Prepare YouTube search** opens an editable local draft. Or say “search YouTube for C++ tutorials” / “YouTube par Hindi songs search karo”. Review the exact query and the external app before tapping **Open search in YouTube**. Only the installed official YouTube app receives it; no browser fallback, autoplay or control of results. YouTube may send the query to its servers or save it to your account.
- “Open selected app info”: open Android’s own App info page for the selected package. Arrow does not toggle settings.
- Type and tap **Preview command**, or speak and wait for the final transcript. Review the action, visible app name, and package before tapping **Confirm and open**. Confirmation is single-use and expires. Editing, closing the panel or losing focus cancels a pending review. Arrow can report Android accepted its request, not what happened afterwards.
- These commands do **not** accept open-ended requests, chain multiple operations, type into other apps, make purchases, send messages, or use accessibility gestures.

No screenshot, package names, speech transcript or prompt leaves the local command flow for a model. The chosen handle is not a persistent favorite. To remove the local selection, close the command panel.

Validation: `cd mobile && npm run typecheck && node --test tests/phone-commands.test.mjs`. Device/OEM defaults, on-device recognition language availability and positive camera launch depend on the Android system and require runtime validation.

## Hands-free in Chat

On **This Phone → Chat → Hey Arrow · hands-free**, install an offline Hindi (India) or English (India) recognizer on Android 13 or newer. Select a language. Mixed Hindi/English commands are matched locally when the installed recognizer produces the expected words; mixed-language ASR quality depends on that recognizer. Choose a 1- or 3-minute limit and a silence hint (Android may ignore the hint). The panel stops after six chat turns, loss of foreground, or a manual stop. No unrestricted background ASR.

- **Phone commands only** works without a relay. Say “Hey Arrow, camera kholo”, “YouTube par electric cars search karo”, “neeche scroll karo”, or “search mein electric cars likho”. Arrow releases the microphone and opens a **local draft**, not an authorization. For launchers, review and confirm the resolved app. For a navigation step, select an installed app in the Overlay Phone Agent, review the editable plan and approve the action on its visible panel. Unsupported commands do not execute.
- “Meri photo lo”, “choose a photo”, and “prepare this photo for sharing” prepare a local review. Nothing is captured, written or shared by speech alone; the user controls the native camera, pick and share steps.
- With a **configured relay**, choose **Chat and commands**, read the destination, and start with auto-send. Say “Hey Arrow, what is gravity?” After the reply, ask a follow-up; the configured provider receives the question and recent chat turns as text, not audio. Keep auto-send off in a public place. Device-command drafts are not added to that relay conversation.
- **Read replies aloud** is separately opt-in. Complete sentences can begin playing before the reply finishes. Possible private content stops subsequent speech and follow-ups; input filters are conservative and cannot identify every personal detail. Avoid enabling read-aloud around others. **Interrupt reply and listen** stops playback; the next turn begins after the response finishes. This is touch interruption, not acoustic full-duplex barge-in. OpenAI Live Voice is a separate opt-in flow with live barge-in.
- The microphone-level bars use actual Android RMS reports; no synthetic waveform. Partial transcription stays in the open Chat panel. Say “Arrow ruk ja”, “रुको”, or “stop listening” while listening. Tap **Stop hands-free** to cancel listening, pending transport, speech and a pending draft. Backgrounding Chat disarms the session; another app cannot keep this React Native microphone running.
- With the optional wake engine already armed, start the Chat session explicitly: Arrow waits for a fresh one-use detection before claiming the microphone. A timeout or stale wake ticket cannot start recognition. An accepted keyword can open a question without requiring the user to repeat “Hey Arrow”. There is no forced background launch or automatic cloud conversation.
- The separate notification/open-app path and re-arming need a visible focused activity and Android-granted permissions. Validate this on each supported OEM. Recognition quality, real acoustic latency, normal/realtime barge-in, Bluetooth audio routing and screen-off battery impact require a physical device.

Automated checks: `cd mobile && npm run typecheck && node --test tests/voice-phone-session.test.mjs tests/hands-free.test.mjs tests/phone-commands.test.mjs tests/phone-agent.test.mjs`.
