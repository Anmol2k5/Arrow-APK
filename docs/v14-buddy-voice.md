# Buddy commands and saved voice shortcuts

Buddy runs its command recognizer locally on supported Android 13+ Overlay builds.
Availability of an offline recognizer and its language packs depends on the phone.
The grammar supports English, Romanized Hindi and Devanagari; it does not
translate arbitrary requests. Device language support is separate from parsing.

Examples: “YouTube kholo aur electric cars search karo”, “Chrome mein Delhi
weather search karo”, “Maps par cafes dhundo”, “search Spotify for lo-fi”.
The search is bound to one known package and reviewed destination; no arbitrary
URL, fallback handler or broad web intent is launched. Missing app, ambiguous
handler or failed ownership checks mean no search. The receiving app may use
its own network to service the search. Recent local context can resolve a
follow-up while the conversation is active; switching apps clears earlier query
context. Ordinary foreground package proof does **not** verify search results.
“Draw a simple solar system and explain it” targets Arrow's own lesson route
without starting narration or enabling the microphone on its own.

## Teach Buddy one shortcut

1. In Settings → Assistant controls → **Saved Buddy voice shortcuts**, select
   **Learn next verified command**. Enable the optional result check for Buddy.
2. Within two minutes, give a supported Buddy command. Only a fresh, verified
   plain app launch or verified YouTube search is eligible. Camera capture,
   setting changes, arbitrary gestures, credentials and send/delete operations
   aren't eligible. A package launch alone can't teach a search.
3. Within two minutes of verification, reopen the list and **Review & name**
   it. Read the target and exact search words before saving. Nothing is learned
   merely from invoking Buddy. Pending examples expire and emergency Stop drops them.
4. Say **run shortcut study mode** (or **shortcut chalao study mode**).
   The saved name selects a semantic command, never a saved authorization.
   The same current-session review/dispatch checks apply. Disable, rename or
   delete it in Settings; revocation invalidates a pending replay.

The eight saved entries are in Arrow's private, Android-backup-excluded storage,
not the relay, cloud memory or learned touch coordinates. Clear app data to
remove all entries. A corrupt file cannot be replayed; erasure requires explicit
confirmation. A name and its query are each visible to the user before saving.

Android API compilation and JVM tests cover parsing, bounded persistence,
reference-to-entry validation, disable/delete, timeouts, and rejected commands.
They do not demonstrate recognition on a particular OEM/language pack, live
results in third-party apps, or finger/voice interaction with the dialogs.
See [model and account readiness](model-account-readiness.md) for the separate
official ChatGPT sign-in and optional Google/email backend prerequisites.
