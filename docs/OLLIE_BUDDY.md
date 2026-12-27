# Buddy voice navigation

On Android 13 or newer, enable Arrow's Accessibility service, overlay and microphone permissions. Use on-device speech and enable **Verify launches and searches locally**. Open a single supported app and speak to Buddy. The examples assume the app actually exposes the named controls.

* **Show me Collections then Photos** — Review the task and follow the blue ring. Tap or swipe yourself. Buddy checks the next screen before showing the next target. Try **Mujhe dikhao Photos** or **मुझे दिखाओ Photos** for localized prompts. The guide stops on a wrong turn or after about 15 seconds without proof of progress.
* **Do it for me, open Photos** — Review the task first. A directly matched public navigation button with a matching app-owned ID can skip the extra tap prompt. Other controls remain subject to review or refusal. This permission ends with the task.
* **Stop** — Use Buddy's Stop control to dismiss the guide and cancel pending work. Stop cannot undo a completed tap or recall data already uploaded.

These modes support up to six navigation steps within the active app. They do not grant blanket permission to type, submit forms, share screen contents or act in another app.

## Optional Sarvam API

Choose Sarvam in navigation API setup with your own key. API charges may apply. Navigation planning, command transcription and voice hints are separate operations.

* Say **Sarvam voice** using on-device recognition. Approve one recording, wait for **Speak now**, and say a navigation command. The recording lasts up to seven seconds. A separate confirmation sends that WAV to Sarvam for transcription. The resulting task still requires review. Switching to another window invalidates the pending action.
* **Generate six Sarvam voice hints** sends six fixed tap and scroll phrases in English, Hindi and Hinglish. The audio cache lives in memory. Choose **Use offline guide voice** to clear it. Offline speech depends on installed voices.

## Device checks before release

Verify touch-through and ring alignment at different font sizes, with animation disabled and after rotation. Stop during recording, before sending and during playback. Decline audio upload and check for zero transcription calls. Switch apps while awaiting a transcript and confirm no tap occurs. Check a real provider response and an invalid key separately. Test a duplicate target and an unexpected screen, and confirm that neither produces false success.

The spotlight adapts [Ollie](https://github.com/NikhilRaikwar/ollie)'s SpotlightView. Its MIT notice ships in Android assets under licenses/voice-ollie.txt. This integration uses Arrow's runtime. It does not include Ollie's proxy or document scanner.
