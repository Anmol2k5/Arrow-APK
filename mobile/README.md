# Arrow Mobile

**Home** opens with Start chat, Screen guide (when supported) and Quick tools.
Find Activity in Settings. For personal text chat, enter an OpenAI API key in
**API key**. Arrow holds it in memory for the session. Sending a message sends
recent chat directly to OpenAI (GPT-4.1 mini) and may incur API charges.
Remove the key before switching to relay chat. Changing the key clears open
chat and drafts. Never enter a provider key in a relay field.

Alternatively configure the [Arrow HTTPS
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

## In-app updates for vansh-dev

For Cloudflare hosting without an Expo account, follow the [signed Worker setup](../cloudflare/README.md). Cloudflare takes priority when its subdomain is configured.

### Alternative Expo hosting

Open **This Phone → Settings → App updates** in the combined base Android APK.
Opening Settings checks the Expo update service. Tap **Update available** to
download, then **Restart Arrow** when ready. Save work first because restarting
clears in-memory sessions. A completed download also applies on the next cold
start. The transfer can include a patch, a full JavaScript bundle and changed
assets. It does not replace Android native code.

### One-time setup

1. Create or select the team's project on expo.dev (slug `arrow-mobile`).
   In GitHub repository settings, add Actions **variables** named
   `ARROW_EAS_PROJECT_ID` (public project UUID) and `ARROW_EAS_OWNER` (account
   or organization name). Set the same environment variables in the shell
   used for publishing. Keep Expo credentials out of Git.
2. From `mobile/` on `vansh-dev`, run `npm ci`, then sign in with
   `npx eas-cli login`. Verify the project with `npx eas-cli project:info`.
   Use `npx eas-cli channel:create vansh-dev` once for a new channel. Verify
   with `npx eas-cli channel:view vansh-dev` that it maps to the
   `vansh-dev` EAS branch. Git branches and EAS branches are separate.
3. Run **Build Arrow AI ARM64 test APK** on GitHub Actions with branch
   `vansh-dev` and both optional profiles unchecked. Install the base APK
   once. Android requires matching signing keys for an in-place upgrade.
   Keep the original signing key and back up data before any uninstall.
   Builds without the project UUID, Nano and overlay CI builds, and the
   separate Guide-only APK do not receive this channel.

### Publish a compatible change

From a clean, reviewed `vansh-dev` checkout with the same Expo variables
and base build settings, run in `mobile/`:

```sh
npm ci
npm run typecheck && npm test
npx eas-cli update --branch vansh-dev --platform android --message "Describe the change"
```

A push alone does not publish an update. Publishing makes the change available
to everyone on this channel with a matching native fingerprint. Verify with a
visible text change on a test phone, then check that reopening Settings after
restart no longer offers the same update. If the update does not appear, compare
the runtime fingerprints and channel mapping in Expo. Native modules, permissions,
Android code and SDK upgrades generally require another APK with a higher
Android version code. Do not force fingerprints to match.
