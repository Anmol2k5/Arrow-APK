#!/usr/bin/env bash
# Use a throwaway fixture key, never the installable app signer.
set -euo pipefail
d="$(mktemp -d)"
trap 'rm -rf -- "$d"' EXIT
src="$(dirname "$(realpath "$0")")"
cd "$d"
printf 'synthetic\n' > fixture.txt
python3 -m zipfile -c bundle.jar fixture.txt
keytool -genkeypair -storetype PKCS12 -keystore fixture.p12 -alias fixture -storepass fixture-only -keypass fixture-only \
  -keyalg RSA -keysize 2048 -validity 1 -dname CN=Throwaway-Fixture > /dev/null 2>&1
signer=$(keytool -exportcert -keystore fixture.p12 -storepass fixture-only -alias fixture | sha256sum | cut -d' ' -f1)
sign() { java -m jdk.jartool/sun.security.tools.jarsigner.Main -keystore fixture.p12 -storepass fixture-only -signedjar signed.jar bundle.jar fixture >/dev/null; }
verify() { java "$src/VerifyBundleSigner.java" "$1" "$2"; }
sign
verify signed.jar "$signer"
if verify signed.jar "$(printf '0%.0s' {1..64})" 2>/dev/null; then exit 1; fi
if verify bundle.jar "$signer" 2>/dev/null; then exit 1; fi
python3 - <<'PY'
import zipfile
with zipfile.ZipFile("signed.jar","a") as jar: jar.writestr("META-INF/extra.txt", b"unsigned fixture")
PY
if verify signed.jar "$signer" 2>/dev/null; then exit 1; fi
echo 'Signer accepted only the fully signed synthetic bundle.'
