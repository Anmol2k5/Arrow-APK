# Buddy screen help · Overlay build 13

On Android 13 or newer, open **Screen help** on Home. Enable **Arrow Phone Agent**
in Accessibility if you want to use this feature. Start Buddy and switch to
a supported user-installed app. Tap the face and wait for **Speak now**.

- “Is screen pe kya hai?” describes the controls with a short list of known categories.
- “Search kahan hai?” or “Where is Library?” gives the position of a unique control.
- “Circle Library”, “Point to Search” and “Underline Next” ask for animated marks.

A question identifies the foreground package and window. Check the package name
before tapping the approval prompt. The face cancels. No tap means no traversal.
After approval, Buddy pauses speech recognition and reads the selected window
locally for up to ten seconds. It checks for updated controls about once a second.
Tap the live caption or face to end early. Stop ends Buddy. Ask again for a new window.
This mode takes no screenshot, sends no screen content to a model and performs no actions.

Some screens have no accessible names. Multiple matches, missing labels, a keyboard,
split screen, protected fields, system apps and restricted packages may prevent an
answer or highlight. A mark needs enough room around the target. Android may hide
overlays. Check the reported position if the mark is unavailable.

## Source review

| Source | Relevant implementation | Integration decision |
| --- | --- | --- |
| [Freedive](https://github.com/LarryWg/freedive/tree/cb670de257fc8ce84e62dd7118159d6c2af85426) | GuideLabels, GuideMarks, GuideInk and ScreenGuide | Reuse the Kotlin field guards, targeted parser and Android Canvas drawing. ScreenGuide depends on VoiceInteractionSession and AssistStructure. Keep Arrow's existing accessibility service, approval and Stop lifecycle. See THIRD_PARTY_NOTICES.md. |
| [Mobilerun Portal](https://github.com/droidrun/mobilerun-portal/tree/180b77ec3db5a808963d047b37cd6abec52d7ee8) | AccessibilityTreeBuilder, traversal guards and root resolution | Reference only. The AGPL-3.0-or-later app exports detailed JSON and includes network transports. Arrow needs local bounds and a short fixed-vocabulary answer. No Portal code, services or dependencies added. |

## Device checks

1. Decline or ignore the prompt. Ensure no result appears. Approve after changing apps and confirm the stale request is refused.
2. In a user-installed test app, circle a unique button. Scroll it out of view and check that the mark clears. Bring it back and verify its new position.
3. Try two matching buttons, an unlabeled icon, a password field, split screen and an open keyboard. Expect no mark on an ambiguous or sensitive target.
4. Stop, lock, change apps or disable the service during the read. Confirm the marker disappears and a new read requires a new approval.
