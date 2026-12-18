#!/usr/bin/env bash
# Isolated Java 17+/Python 3 toolchain check. Supply an Android-compatible org.json JAR.
set -euo pipefail
test_dir="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$test_dir/../../.." && pwd)"
: "${ARROW_ANDROID_JSON_JAR:?Set ARROW_ANDROID_JSON_JAR to the absolute path of an Android-compatible org.json jar}"
[[ -r "$ARROW_ANDROID_JSON_JAR" ]] || { echo 'Android JSON JAR is not readable.' >&2; exit 1; }
work="$(mktemp -d)"
relay_pid=""
cleanup() {
  if [[ -n "$relay_pid" ]]; then kill "$relay_pid" 2>/dev/null || true; fi
  rm -rf -- "$work"
}
trap cleanup EXIT
openssl req -x509 -newkey rsa:2048 -nodes -keyout "$work/key.pem" -out "$work/cert.pem" -days 1 -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost' 2>/dev/null
keytool -importcert -noprompt -alias fixture -file "$work/cert.pem" -keystore "$work/trust.p12" -storepass testpass 2>/dev/null
cd "$repo"
python3 -B "$test_dir/fixture_relay.py" "$work" &
relay_pid=$!
for _ in $(seq 1 25); do [[ -s "$work/port" ]] && break; sleep .12; done
[[ -s "$work/port" ]] || { echo 'Local relay test failed to bind.' >&2; exit 1; }
javac=(java -m jdk.compiler/com.sun.tools.javac.Main)
if command -v javac >/dev/null; then javac=(javac); fi
"${javac[@]}" -source 17 -target 17 -cp "$ARROW_ANDROID_JSON_JAR" -d "$work/classes" phone-guide/src/dev/arrow/phone/GuideVisionClient.java phone-guide/tests/GuideVisionClientTest.java "$test_dir/TransportSmoke.java"
classpath="$ARROW_ANDROID_JSON_JAR:$work/classes"
java -ea -cp "$classpath" dev.arrow.phone.GuideVisionClientTest
java -ea -Djavax.net.ssl.trustStore="$work/trust.p12" -Djavax.net.ssl.trustStorePassword=testpass -cp "$classpath" TransportSmoke "$(cat "$work/port")" "$work/fixture.png"
