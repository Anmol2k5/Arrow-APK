# OpenAI live voice for personal Android testing

Open **This Phone → Chat → Voice on this phone → Open live voice · OpenAI**.
On Android 13+, allow microphone access, enter a fresh provider-issued Realtime
client secret and tap **Start live audio with OpenAI**. Asking for Android
permission alone never starts the mic. This separate online mode can incur API
charges; normal offline turn-by-turn dictation and read-aloud still work as before.

## Credentials

On a trusted machine use OpenAI's [Create client secret](https://developers.openai.com/api/reference/resources/realtime/subresources/client_secrets/methods/create/) endpoint
with a project API key authorized for Realtime. Choose a short expiration
(e.g. 60 seconds) and a **realtime audio conversation** configuration using a
model available in your project, not a transcription-only session. Do not
configure any tools, connectors or sideband execution. Only supply the
resulting short-lived **ek_** token to the phone. Use a trusted transfer method;
a copied secret can remain in the device clipboard. Never enter a normal
project API key into Arrow or send credentials to a chat or issue. No cloud
relay, PC pairing, consumer subscription session or saved provider credential is
used by this mode.

## Data and controls

- Native HTTPS exchanges bounded SDP with only OpenAI's
  [Realtime WebRTC calls endpoint](https://developers.openai.com/api/docs/guides/realtime-webrtc).
  A session setup request can disclose network metadata and incur charges
  even if the user stops before speaking. No redirects, automatic retry, or
  reusable token storage. Stopping cannot recall audio already transmitted.
- A packaged, non-navigable WebView negotiates an audio transceiver with no
  local mic track. No external page, script, hosted JavaScript, native JS bridge
  or screen capture. Only after OpenAI confirms an empty tool list, disabled
  tool selection and interruptible voice turn detection is the mic requested.
  The local media implementation requests echo cancellation and noise reduction
  if the device supports them. No video, device actions, stored transcript,
  saved audio or automatic switch to a different provider.
- Choose English, Hindi, Hinglish, or automatic reply language before starting.
  **Show reply captions** displays only the current incoming spoken reply, capped at
  500 characters. Captions are off by default and cleared when hidden or stopped.
- **Interrupt reply** cuts off current output. Talking over a reply uses provider
  voice activity detection. **Mute microphone** suppresses outbound mic audio
  while the device can still show an in-use mic indicator. **Stop** ends the
  session and releases the mic. Audio focus loss, leaving the screen, timeout
  or losing the activity's focus closes the connection. Returning never restarts.
- WebRTC requires a supported Android System WebView, a working mic/audio
  path and a network that permits media transport. No wake word, background
  recording, live shared screen, tool execution or automatic task authorization.
  Provider language/accent performance is not verified; no guarantee of
  perfectly mixed Hindi/English recognition.

## Evidence and checks still required

Automated tests run the packaged session script with controlled media and
provider-policy events: no mic before policy acknowledgment, rejection of
tool-enabled and oversized responses, mute, interrupt, stop, late mic-delivery
teardown and background teardown. Both native Java classes compile against the
Android SDK. These are not a live OpenAI call or an Android WebView microphone
test. For the consolidated device pass, use a low-budget test project and
non-sensitive audio: verify voice both ways, Hindi and English, a mid-reply
interruption, mute/unmute, focus loss, immediate Stop, denied audio permission,
an expired credential and no restart when returning from background.

### Spoken interruption

The consented foreground OpenAI Realtime session uses WebRTC server voice activity detection, not a second local recording session. New speech silences the current playback locally and clears its captions; the server cancels and truncates the response. Late playback and captions for that response stay suppressed. A new response can restore output only when the server reports playback for its matching response ID. This does not change local/offline dictation or add a background microphone. Android microphone/echo cancellation and latency still need physical-device verification with a configured Realtime connection.
