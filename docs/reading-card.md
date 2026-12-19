# Reading a reply beside another app on Android

In **This Phone → Chat**, choose **Reading card…** under a completed assistant reply. Review the disclosure and press **Open reading card**. No card opens automatically or for a partial reply. The card normally starts full-screen. On a device that supports it, use Android's recent-apps menu to place the card in split screen beside a second app. Menu names and split availability vary by device.

This is a regular private resizable Android Activity, not an overlay, accessibility service or system-wide cursor. It does not read or control the other window, listen, transmit, open links or accept text from external apps. No new Android permission is needed. To end it, press **Close and clear card**. Returning to Chat and explicitly opening another card replaces the prior one.

Arrow keeps just one reviewed answer (up to 8,000 characters) in process for a maximum of five minutes. It uses an opaque local ticket, not the text, in its private Intent. Closing or process death clears access; rotation does not extend the time limit. Hidden views blank their text, saved state doesn't retain it, and the card requests Android screenshot/recents protection. This cannot stop someone looking at the physical display. Recognizable secrets are rejected, but the filter is not exhaustive: use non-sensitive answers.

The card handles pane resizing in place. In a short pane the heading and text scroll while Close remains visible. A configuration that does require Activity recreation can re-read the original in-process ticket, but cannot extend its deadline or resurrect content after process death. These rules have JVM coverage; actual split-screen and text scaling behavior still need an Android runtime check.
