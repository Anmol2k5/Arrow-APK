# Android conversation snapshots

Arrow does not auto-save chats. To keep an explicit local copy, open **This Phone → Chat → Saved conversations → Save current chat**, enter a title, and confirm **Save snapshot on this phone**. Sending a message does not create or update a snapshot. A snapshot contains complete text messages, not drafts, partial replies, screenshots, attachments, provider settings, or pairing records. Arrow checks for recognizable credentials, including the active relay token, but cannot recognize every secret you may paste; do not save sensitive material you do not want to keep locally.

Saved conversations are encrypted with Android's device-backed SecureStore, scoped to the app, and not synced. Limits are eight snapshots, 24 messages per snapshot and bounded UTF-8 storage; exceeding a limit does not silently truncate or overwrite an earlier snapshot. Search matches titles or complete message text locally. You can preview, pin, rename, delete one, or delete all.

**Load messages into chat** is separate from preview. Arrow shows the existing destination and asks for confirmation before it replaces the open chat or draft. Loading never sends anything. A later explicit Send can include the loaded messages as context; saving different relay settings clears the open chat as usual. Only saved copies are affected by archive deletion; previously sent requests cannot be recalled. The archive is separate from clears in the live chat and in the optional memory/activity panel.

Prompt skills can be favorited and duplicated into a draft-only editor. Activity logging remains off by default and stores only category, result and a minute timestamp when explicitly enabled. Activity can be filtered or deleted without changing saved conversation snapshots.

JVM/unit tests are not proof of physical device storage or Android backup behavior; the bundled release still needs one consolidated device pass.

A saved snapshot can also contain a **user-written local summary**. The summary is shown in the preview and searchable here, but it is never loaded into chat context or sent to a provider. Saving a blank summary removes it. Earlier saved snapshots remain readable without a storage rewrite; their format is upgraded when you next edit the archive.

In **Activity → Review redacted export**, the app previews the exact text for all currently saved entries regardless of filters. The report contains only UTC dates, allowlisted activity categories, and outcomes. It gives no exact times, conversation/device content, credentials, or recipients. **Open share sheet** rechecks the exact reviewed text before passing it to Android; the app does not choose a recipient or send it itself.
