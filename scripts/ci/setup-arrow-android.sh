#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?GitHub Actions Android SDK is required}"
sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$sdkmanager" ]]; then
  sdkmanager="$(find "$ANDROID_HOME/cmdline-tools" -type f -name sdkmanager | sort -V | tail -n1)"
fi
test -x "$sdkmanager"
bash "$(dirname "$0")/install-sdk-packages.sh" "$sdkmanager" 'platforms;android-37.0' 'build-tools;36.0.0' 'build-tools;37.0.0' 'ndk;27.1.12297006' 'cmake;3.30.5' 'platform-tools'
# Android's SDK package name includes .0; Expo/AGP may look for the SDK under 37.
if [[ ! -e "$ANDROID_HOME/platforms/android-37" ]]; then
  if [[ -w "$ANDROID_HOME/platforms" ]]; then
    ln -s android-37.0 "$ANDROID_HOME/platforms/android-37"
  else
    sudo ln -s android-37.0 "$ANDROID_HOME/platforms/android-37"
  fi
fi
test -s "$ANDROID_HOME/platforms/android-37/android.jar"
test -x "$ANDROID_HOME/build-tools/37.0.0/apksigner"
test -x "$ANDROID_HOME/cmake/3.30.5/bin/cmake"
test -s "$ANDROID_HOME/ndk/27.1.12297006/source.properties"
test -x "$(dirname "$sdkmanager")/apkanalyzer"
if [[ -n "${GITHUB_PATH:-}" ]]; then dirname "$sdkmanager" >> "$GITHUB_PATH"; fi
