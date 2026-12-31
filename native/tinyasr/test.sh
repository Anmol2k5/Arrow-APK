#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
lib=$1
models=$2
json=$3
cc -shared -O2 -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -I"$lib/include" bridge.c "$lib/target/release/libtinyasr.a" -lm -lpthread -ldl -o "$tmp/libarrow_asr.so"
javac -cp "$json" -d "$tmp" Smoke.java ../../mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/TinySpeech.java
ffmpeg -nostdin -hide_banner -loglevel error -f lavfi -i 'flite=text=open camera:voice=slt' -af 'apad=pad_dur=4,aresample=16000' -ac 1 -f s16le "$tmp/input.pcm"
java -Djava.library.path="$tmp" -cp "$tmp:$json" dev.arrow.apk.Smoke "$models" "$tmp/input.pcm"
