# Arrow Mobile

**This Phone** opens standalone Ask by default. Configure the [Arrow HTTPS
relay](../vision-relay/README.md) with its relay access token (not a provider
key). Nothing is sent during setup. Send explicitly to get a streamed reply
with recent chat context. Stop cancels the current request. Chat and its relay
settings are session-only, and changing the relay clears the chat.

The on-phone settings guide opens a supported Android Settings page only after
confirmation. It cannot read or change the current value; you mark the outcome
yourself. Phone Guide screenshot consent and relay settings remain separate.

On Android 13+ you can explicitly dictate in Hindi or English when that
language is installed on the Android on-device recognizer. The transcript
goes to the editable draft, not directly to a relay. Read aloud requires an
installed voice marked offline by the Android TTS engine. Arrow does not
fall back to a network speech provider.

**Saved prompts** are optional templates stored on this device. Use loads a
prompt into the editable composer; Arrow sends nothing until you tap Send.
Saved prompts can be edited, individually removed, or deleted together.
Do not put API keys, relay access tokens, or other credentials in prompts.

**Paired PC** pairs with the Arrow desktop companion and streams answers.
Select **Include PC screen** to send an explicit screen request, then use the
screenshot marker to find the target. Screen sharing must also be enabled on
the PC.

Use **Hold to talk** to record a short question. Arrow transcribes the clip
using the PC's configured speech provider, then sends the question. When the
PC allows verified clicks, **Click on PC** asks you to confirm the labeled
control in the screenshot.

## Run a native build

Install the JavaScript dependencies from this directory. Android builds need
Android Studio and the Android SDK. iOS builds need Xcode on macOS.

```sh
npm ci
npm run android
# On macOS for iOS
npm run ios
```

Select **Pair a phone** in the desktop tray. The phone accepts the QR code or
the pairing link. Use an HTTPS desktop address with a certificate the phone
trusts. See [Arrow Mobile preview](../docs/mobile-companion.md) for desktop setup.
For Android USB development, install a debug build with `npm run android` and
forward the desktop port using `adb reverse tcp:18766 tcp:18766`. Expo's
Android debug manifest allows loopback HTTP. The app requires HTTPS in release
builds and restricts debug HTTP to loopback addresses.

Run the TypeScript and protocol checks locally. Expo exports can also check both
JavaScript bundles on Linux without the native SDKs.

```sh
npm run typecheck
npm test
npx expo export --platform all
```
