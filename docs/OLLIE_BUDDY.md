# Buddy voice navigation

On Android 13 or newer, enable Arrow's Accessibility service, overlay and microphone permissions. Use on-device speech and enable **Verify launches and searches locally**. Open a single supported app and speak to Buddy. The examples assume the app actually exposes the named controls.

* **Show me Collections then Photos** — Review the task and follow the blue ring. Tap or swipe yourself. Buddy checks the next screen before showing the next target. Try **Mujhe dikhao Photos** or **मुझे दिखाओ Photos** for localized prompts. The guide stops on a wrong turn or after about 15 seconds without proof of progress.
* **Do it for me, open Photos** — Review the task first. A directly matched public navigation button with a matching app-owned ID can skip the extra tap prompt. Other controls remain subject to review or refusal. This permission ends with the task.
* **Stop** — Use Buddy's Stop control to dismiss the guide and cancel pending work. Stop cannot undo a completed tap or recall data already uploaded.

These modes support up to six navigation steps within the active app. They do not grant blanket permission to type, submit forms, share screen contents or act in another app.

## Navigating across apps

Try **Open Atlas then go to Cobalt then open Lantern then select Orbit**, substituting your own installed apps and destinations. Review the package names and destinations together. With local planning, that review covers scrolling and selecting structurally verified named tabs. Buddy checks the foreground app and waits for evidence of each destination before opening the next app. A configured online planner still requires a separate review in each app. Search, explicit taps and uncertain controls retain their own checks.

If several offline routes are available, Buddy can suggest a single menu entry for review. When Android rejects an intermediate action, Buddy watches for delayed changes before trying a different route. Stop, a changed screen during recovery or an ambiguous menu ends the attempt. A rejected final tap is never retried automatically.

After a reviewed menu opens, Buddy can suggest up to two unfamiliar intermediate buttons per offline task. Each panel must reveal just one eligible new button. Check the suggested label against your goal before tapping to approve. Buddy checks the screen again before acting. Several new buttons, a sensitive control or a missing destination can leave the task unfinished.

When an online planner responds, Buddy compares the current screen with the one used for that request. If the controls changed, Buddy discards the old answer and looks again within the same three-call limit. A different app or window ends the task. Unfamiliar labels require renewed sharing approval on the new screen.

## Optional Sarvam API

Choose Sarvam in navigation API setup with your own key. API charges may apply. Navigation planning, command transcription and voice hints are separate operations.

* Say **Sarvam voice** using on-device recognition. Approve one recording, wait for **Speak now**, and say a navigation command. The recording lasts up to seven seconds. A separate confirmation sends that WAV to Sarvam for transcription. The resulting task still requires review. Switching to another window invalidates the pending action.
* **Generate six Sarvam voice hints** sends six fixed tap and scroll phrases in English, Hindi and Hinglish. The audio cache lives in memory. Choose **Use offline guide voice** to clear it. Offline speech depends on installed voices.

## Device checks before release

Verify touch-through and ring alignment at different font sizes, with animation disabled and after rotation. Stop during recording, before sending and during playback. Decline audio upload and check for zero transcription calls. Switch apps while awaiting a transcript and confirm no tap occurs. Check a real provider response and an invalid key separately. Test a duplicate target and an unexpected screen, and confirm that neither produces false success.

The spotlight adapts [Ollie](https://github.com/NikhilRaikwar/ollie)'s SpotlightView. Its MIT notice ships in Android assets under licenses/voice-ollie.txt. This integration uses Arrow's runtime. It does not use Ollie's proxy.

## Scan & Explain

Say **Scan and explain** or **Scan karke samjhao**, or tap **Screen help → Scan & Explain**. Use an Android 9+ build with bundled OCR. Connect ChatGPT or configure an API provider (including Sarvam) before opening the scanner for AI explanations.

1. Select Hindi / Devanagari if required. Take a photo or pick a single image or PDF. The limits are 10 MiB, eight PDF pages and 8,000 recognized characters.
2. Check the OCR against the original. Remove private details and correct errors. A missing page or an unreadable field can change the meaning.
3. Choose English, Hindi or Hinglish, then simple explanation, dates and amounts, next steps or spoken summary. Tap Explain and check the recipient before Send once.
4. Read the result or tap Read aloud for an installed offline voice. Review text lets you choose another focus. Each new explanation requires a new approval.

Arrow uses bundled OCR instead of uploading files to Sarvam Document AI. Only the reviewed text and explanation instructions go to the approved AI provider. Android camera and document providers have their own storage policies. Answers are displayed as text and cannot trigger Agent actions. Leaving the scanner, except for its picker or camera, discards the review. Stop cannot retract an upload already sent.

Before release, test a rotated bill photo, a mixed-script PDF with a blank page, a locked PDF, an oversized file, camera permission denial, cancellation during OCR and upload, offline TTS, and both ChatGPT and API responses on a phone.

## Follow up on a verified app search

Use on-device recognition with **Keep talking** and **Verify launches and searches locally** enabled. In a supported app, search for an exact title. Once Buddy verifies the results, try one of these on the next voice turn.

* **Open that result** or **isko kholo** — Buddy requires the original search field value and one unambiguous matching result. Review the named control. Buddy checks the detail heading after the tap.
* **Search the same in Atlas** or **Atlas mein bhi wahi search karo** — replace Atlas with a uniquely named installed app. Check the destination and original words before approving. The app must support the search handoff or expose a supported search editor.

This follow-up keeps the verified search phrase in memory for one turn, up to 60 seconds. A draft, failed search or standalone launch cannot create it. Stop, a changed window, a different command or disabling follow-up invalidates it. Other existing app-specific history features have their own retention rules. No model receives this follow-up query for navigation planning.

For device testing, change the result title before reviewing, switch apps while the destination review is showing, and try an ambiguous result. Check that no stale tap or unapproved cross-app search occurs.

## Icon guidance and recovery

When a navigation control lacks a label, Buddy can use an unambiguous app-owned icon identifier or one contained image child for a manual blue-ring guide. If a named target is missing and the planner abstains, Buddy can offer a separately approved local visual lookup on Android 14+. Each step has one visual attempt. Check the highlighted control before tapping. Neither a screenshot match nor an icon hint counts as success. Arrow checks the destination again before continuing. A late first sign of progress gets a short additional verification interval without another tap.

## Buddy controls and speech

Hold the floating face to pause the current turn. **Scan** opens the scanner and leaves listening paused. **Recent** displays up to four status entries from the last three minutes. **Clear** erases those entries. The list uses fixed descriptions rather than app names, search phrases, document text or transcripts. It lives in memory and is cleared with the session or a request to forget context.

In Buddy speech preferences, **Auto** and **Hinglish** request English/Hindi switching on supported Android 14+ recognizers. Install both offline packs. Optional spoken status replies use installed offline voices. Response language uses script and common Hinglish words as hints, with English or Hindi available as manual overrides. Spoken completion cues are suppressed during continuous listening, hands-free wake and media playback.

Scan & Explain suggests a language from the OCR text. You can change it before sending. It can show key points, a suggested next step and a separate spoken summary. Amount and due-date cards require unique verbatim lines from your reviewed text. The model can still misinterpret a line, so check the original. Suggestions are displayed only.

## Unfamiliar destinations

In a supported third-party app, try **Switch to the Quartz tab** with a real tab name. If the app exposes its navigation as a repeated group of buttons without Android tab metadata, Buddy can offer a separate button review. It checks for a unique safe label and verifies that the selected button belongs to the same group on two fresh observations. This path does not enable automatic tapping of ordinary buttons.

For **Quartz खोलो** or **Open Quartz**, launcher resolution takes precedence. With on-device speech and verification enabled, a zero-match launcher lookup can offer an exact visible control in the current app. Ambiguous installed apps do not qualify. This fallback stays local, requires review, and cannot explore menus or scroll to find the control.

The device-engine test script writes two distinct reports. The original DeviceBrain benchmark remains in v4-heldout-summary.json. The separate buddy-new-destinations.log replays its unfamiliar destinations in AgentRuntime with simulated approvals, a simulated launcher miss and fresh fixture screens. It does not test the Android launcher, microphone or physical input.
