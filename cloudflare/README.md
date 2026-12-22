# Signed Android updates for vansh-dev

This development channel serves one current release through Workers Static Assets.
No Expo account, R2 bucket or custom domain is required. The Worker and files are
public. Never bundle credentials. The app checks the manifest signature with the
certificate embedded in the base APK. This delivers a full JavaScript bundle and
assets, with a 25 MiB limit per file. Native changes need a new signed APK.

## Quick setup for vansh10180410.workers.dev

Use a fresh checkout of vansh-dev on the release owner's computer with Node 24.
From the repository root run:

```sh
npm ci --prefix mobile
npm ci --prefix cloudflare
cd cloudflare
npx wrangler login --browser=false
cd ..
node cloudflare/connect.mjs
```

Skip login if already signed into the account that owns vansh10180410.
The command generates a key once in the home directory under arrow-signing,
copies the public certificate to mobile/update-cert, prepares a signed Android
release and deploys it publicly. Add --dry-run to skip login and deployment.
Back up the entire arrow-signing folder privately. Never upload that folder.
Commit and push only mobile/update-cert/certificate.pem to vansh-dev.
The base test APK workflow uses vansh10180410 when that certificate is present
and no repository override is set. Dispatch Build Arrow AI ARM64 test APK
on vansh-dev with both optional profiles off. Install this APK once.

For later compatible releases, run node cloudflare/connect.mjs on the same
machine from a reviewed vansh-dev checkout. Re-run npm ci for changed lockfiles.
A fresh clone on the same machine can reuse the private key. A new machine
needs the backed-up key. Do not rotate it for a normal update.

## Manual setup for a different account

1. Sign up at https://dash.cloudflare.com/sign-up and verify your email. Under
   Workers & Pages, register a workers.dev subdomain. For example, if it is
   teamname.workers.dev, use only teamname below. Keep the worker name arrow-updates.
2. On the release owner's computer with Node 24, from the repository root run
   these commands once. Use a new private directory and keep a secure backup
   of the signing key. Never share the key or put it in Git or Cloudflare.

```sh
export ARROW_WORKERS_SUBDOMAIN=teamname
export ARROW_UPDATE_KEY="$HOME/arrow-signing/private-key.pem"
(cd cloudflare && npm ci && npx wrangler login)
cd mobile
npm ci
(umask 077 && mkdir "$HOME/arrow-signing" && npx expo-updates codesigning:generate \
  --key-output-directory "$HOME/arrow-signing" --certificate-output-directory update-cert \
  --certificate-validity-duration-years 5 --certificate-common-name ArrowDev)
cd ..
```

3. Commit only the public mobile/update-cert/certificate.pem from that generation.
   In GitHub Actions repository variables set ARROW_WORKERS_SUBDOMAIN to the
   same label. This takes precedence over EAS on the vansh-dev base build.
   Run Build Arrow AI ARM64 test APK from vansh-dev with optional profiles off.
   Install it on the test phone. A new certificate requires rebuilding the APK.
   Before the first deployment, checks may show a connection error.

## Publish from the release owner's computer

Use the same environment variables, lockfiles, certificate and native settings as
the APK. Run from the repository root on a reviewed vansh-dev commit. Generate
the native project from a clean checkout as in CI. The export replaces mobile/dist.

```sh
(cd mobile && npm ci && npm run typecheck && npm test && npx expo prebuild --platform android --no-install)
cd cloudflare
npm ci
node --test response.test.js
node prepare.mjs && npx wrangler deploy --dry-run
```

Review the printed runtime and account. When ready to make this update public,
run `npx wrangler deploy` in cloudflare. Only deploy after successful preparation.
Use a clean public/ directory for each release to avoid retaining obsolete assets.
The phone needs a matching runtime fingerprint. Check This Phone → Settings →
App updates, download, restart and verify a visible change. Check again for no
update. A push alone never deploys. To revert, prepare and publish the last
known-good compatible source as a new release.
