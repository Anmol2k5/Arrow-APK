#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")/../.." && pwd)"; t="$(mktemp -d)"; trap 'rm -rf "$t"' EXIT
synthesize(){ ffmpeg -nostdin -y -hide_banner -loglevel error -f lavfi -i "flite=text='$2':voice=$voice" -af "atempo=$3,volume=$4,aresample=16000" -ac 1 -f s16le "$t/$1.pcm"; }
# A generated speaker enrolls three examples. Held-out trials vary speech rate/gain.
for voice in slt rms awb; do
synthesize train0 'hey arrow' 1.0 1.0; synthesize train1 'hey arrow' 0.92 0.83; synthesize train2 'hey arrow' 1.09 1.1
synthesize yes0 'hey arrow' 1.15 0.64; synthesize yes1 'hey arrow' 0.84 0.49; synthesize yes2 'hey arrow' 1.05 1.18
# Additional independent evaluation split (not used for threshold selection).
synthesize yes3 'hey arrow' 0.98 0.84
python3 - "$t/yes3.pcm" <<'PYNOISE'
import array,random,sys
p=sys.argv[1]; a=array.array('h');a.frombytes(open(p,'rb').read()); r=random.Random(2026)
a=array.array('h',[max(-32768,min(32767,v + r.randint(-90,90))) for v in a]);open(p,'wb').write(a.tobytes())
PYNOISE
i=0; for phrase in 'hello' 'hey' 'arrow' 'yellow' 'another chair' 'hey willow' 'okay google' 'open camera' 'aero plane' 'turn around' 'yes please' 'tomorrow' 'thank you' 'hey apple' 'hair' 'narrow road' 'hello there' 'rain today' 'are you there'; do synthesize "no$i" "$phrase" 1 1; ((i+=1)); done
mkdir -p "$t/classes"
if command -v javac >/dev/null; then javac -d "$t/classes" "$here/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/WakeAcoustic.java" "$here/qa/wake/WakeAudioTest.java"; else java -m jdk.compiler/com.sun.tools.javac.Main -d "$t/classes" "$here/mobile/modules/arrow-phone-guide/android/src/main/java/dev/arrow/apk/WakeAcoustic.java" "$here/qa/wake/WakeAudioTest.java"; fi
echo "Simulated enrolled speaker: $voice"
java -cp "$t/classes" WakeAudioTest "$t"
done
