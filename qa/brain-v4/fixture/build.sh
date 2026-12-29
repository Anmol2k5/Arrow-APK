#!/usr/bin/env bash
# Build one standalone, permissionless fixture with a novel application identity.
# A new seed changes identity, hierarchy, language and control presentation; never install on a personal phone automatically.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
seed=${1:?give a nonnegative decimal seed}; [[ $seed =~ ^(0|[1-9][0-9]{0,5})$ ]] || exit 2
key=$(realpath "${2:?path to the disposable Expo test debug.keystore}")
[[ $(basename "$key") == debug.keystore ]] || { echo "Use only the disposable debug keystore." >&2; exit 2; }
# Refuse a renamed production key, even if its path or password happens to look like the template.
# SHA-256 of the public Expo/RN disposable debug certificate used for the QA fixtures.
cert=$(keytool -exportcert -alias androiddebugkey -keystore "$key" -storepass android | sha256sum)
[[ ${cert%% *} == fac61745dc0903786fb9ede62a962b399f7348f0bb6f899b8332667591033b9c ]] || { echo 'Unexpected test certificate' >&2; exit 2; }
out=$(realpath -m "${3:?new output APK path}"); test ! -e "$out"; mkdir -p "$(dirname "$out")"
sdk=${ANDROID_HOME:?}; tool="$sdk/build-tools/37.0.0"; jar="$sdk/platforms/android-37/android.jar"
tmp=$(mktemp -d); trap 'rm -rf -- "$tmp"' EXIT
mkdir "$tmp/classes" "$tmp/dex"
hex=$(printf '%x' "$seed")
cat > "$tmp/AndroidManifest.xml" <<XML
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.arrowqa.holdout.f$hex" android:versionCode="1" android:versionName="1">
  <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36"/>
  <application android:label="Field log $hex" android:allowBackup="false" android:usesCleartextTraffic="false" android:theme="@android:style/Theme.Material.Light.NoActionBar">
    <activity android:name="dev.arrow.qa.holdout.BoardActivity" android:exported="true">
      <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
    </activity>
  </application>
</manifest>
XML
printf 'package dev.arrow.qa.holdout; final class BuildSeed { static final int SEED=%d; }\n' "$seed" > "$tmp/BuildSeed.java"
javac -source 8 -target 8 -bootclasspath "$tool/core-lambda-stubs.jar:$jar" -d "$tmp/classes" "$here/Board.java" "$here/BoardActivity.java" "$here/RuntimeFieldBoard.java" "$tmp/BuildSeed.java"
(cd "$tmp/classes" && zip -q -r "$tmp/classes.jar" .)
"$tool/d8" --lib "$jar" --min-api 24 --output "$tmp/dex" "$tmp/classes.jar"
"$tool/aapt2" link -I "$jar" --manifest "$tmp/AndroidManifest.xml" -o "$tmp/raw.apk"
(cd "$tmp/dex" && export TZ=UTC && touch -t 198001020000 classes.dex && zip -qX "$tmp/raw.apk" classes.dex)
"$tool/zipalign" -f 4 "$tmp/raw.apk" "$tmp/align.apk"
"$tool/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false --out "$tmp/signed.apk" "$tmp/align.apk"
"$tool/apksigner" verify --verbose "$tmp/signed.apk" >/dev/null
[[ $(apkanalyzer manifest application-id "$tmp/signed.apk") == "org.arrowqa.holdout.f$hex" ]]
perms=$(apkanalyzer manifest permissions "$tmp/signed.apk"); [[ -z "$perms" ]]
cp "$tmp/signed.apk" "$out"; sha256sum "$out"
