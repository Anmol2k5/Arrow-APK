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

## Hands-free questions in Chat

Configure a relay and install offline speech recognition and read-aloud voices for English (India) or Hindi on Android 13+. In Chat, choose **Hey Arrow · hands-free**, choose the language and start with auto-send. After granting microphone access, reopen the control and start again if needed.

1. Wait for the listening indicator. Say “Hey Arrow, what is gravity?” or say “हे एरो” and wait for the question prompt.
2. After the spoken answer, wait for the follow-up indicator and ask “Can you give an example?” Silence returns to wake mode.
3. Say “Stop” while listening, tap Stop at any time, or leave Chat.

The microphone uses short foreground recognition sessions with possible gaps. Nearby voices can trigger sending. Only use this in private. The relay receives question text and recent conversational context. The session reads up to 740 characters per answer and ends after six questions, six consecutive misses or three minutes. Voice questions do not authorize Phone Agent actions.
