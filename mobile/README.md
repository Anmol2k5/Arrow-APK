# Arrow Mobile

This Expo app pairs with the Arrow desktop companion and streams answers.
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
