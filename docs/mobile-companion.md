# Arrow Mobile preview

Arrow Mobile can pair with the running desktop app, ask by text or voice,
stream answers from its configured provider, and show a cropped view of the
active PC app on request.
For a verified request such as **Point to the Export button**, the phone marks
the control on its screenshot and Arrow points on the PC when the desktop
query is idle.

## Connect over private HTTPS

1. Run Arrow on the PC with an AI provider configured.
2. Forward a private HTTPS origin you control to `127.0.0.1:18766` on the PC.
   Use a certificate the phone trusts. Preserve the Authorization header and
   disable response buffering for `/v1/ask` so replies arrive as they stream.
   For example, with the PC and phone in the same Tailscale network, use
   `tailscale serve --bg http://127.0.0.1:18766` on the PC and use the private
   HTTPS address that Tailscale prints.
3. Put `ARROW_MOBILE_URL=https://your-private-host` in Arrow’s `.env.local` or
   launch environment and restart. `ARROW_MOBILE_PORT` sets the loopback port
   if you need a different one.
4. In the Arrow tray, choose **Pair a phone…** and **Create pairing code**.
   Scan the invite inside Arrow Mobile or paste it into the pairing screen.
5. Ask a question. For screen-aware answers, enable screen permission in
   Arrow, allow paired phones to see the active app in the pairing dialog,
   then select **Include PC screen** for the question. Bring the relevant app
   to the front before asking.

An invite expires after two minutes and can be redeemed once. **Disconnect
phones** revokes device sessions and stops the companion listener. Pairing
again is required after desktop restart. The phone stores its session in
platform secure storage.

## Talk and click from your phone

- Hold the microphone button in Arrow Mobile and speak. Release it to send
  the recording over the paired connection. Arrow transcribes the clip with
  the PC’s configured speech provider and asks the question. Clips are capped
  at 15 seconds. A cloud speech provider receives the audio for transcription.
- To use **Click on PC**, enable screen sharing and **Allow paired phones to
  click verified controls** in the PC pairing dialog. Ask Arrow to point to a
  named control. If the screenshot offers **Click on PC**, confirm the label
  to activate it. Arrow checks the current foreground window and the control’s
  Windows Accessibility identity again. The button works once and expires
  after about 20 seconds. It requires an accessible control that supports
  activation, such as a button, link, or menu item.

## Develop over Android USB

With an Android development client, an `adb reverse tcp:18766 tcp:18766`
forward allows the desktop to advertise the loopback invite when
`ARROW_MOBILE_URL` is empty. Use the Expo app’s development instructions under
[`mobile/`](../mobile/). Ordinary phone connections use HTTPS. A desktop
listener starts when you create an invite.
