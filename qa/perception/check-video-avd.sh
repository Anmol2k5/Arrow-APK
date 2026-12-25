#!/usr/bin/env bash
# No audio, network or personal files. A fresh, specifically named synthetic AVD is mandatory for instrumentation.
set -euo pipefail
mode="${1:---fixture-only}"
case "$mode" in --fixture-only|--run-avd) ;; *) echo 'Use --fixture-only or --run-avd' >&2;exit 2;; esac
work="$(mktemp -d)";trap 'rm -rf -- "$work"' EXIT
export XDG_CACHE_HOME="$work/cache"; mkdir -p "$XDG_CACHE_HOME"
name=Arrow-QA-silent-frame-study.mp4
ffmpeg -v error -f lavfi -i 'color=white:s=640x360:r=8:d=4' -an -vf "drawbox=x=0:y=0:w=80:h=80:c=red:t=fill:enable='lt(t,2)',drawbox=x=0:y=0:w=80:h=80:c=blue:t=fill:enable='gte(t,2)',drawtext=text='ROTOR TURNS':fontcolor=black:fontsize=52:x=(w-tw)/2:y=(h-th)/2:enable='lt(t,2)',drawtext=text='MAGNET MOVES':fontcolor=black:fontsize=52:x=(w-tw)/2:y=(h-th)/2:enable='gte(t,2)'" -c:v libx264 -g 8 -pix_fmt yuv420p -movflags +faststart "$work/$name"
[[ "$(ffprobe -v error -show_entries stream=codec_type -of csv=p=0 "$work/$name")" == video ]]
for cut in '1.0 ROTOR_TURNS' '3.0 MAGNET_MOVES';do read -r t expected <<<"$cut"
 ffmpeg -v error -ss "$t" -i "$work/$name" -frames:v 1 -vf 'crop=640:150:0:105' "$work/$expected.png"
 [[ "$(tesseract "$work/$expected.png" stdout --psm 7 2>/dev/null | tr -d '\r')" == "${expected//_/ }" ]]
done
echo 'PASS: controlled silent MP4 fixture has two independently decoded/labeled host frames. Not an Android decoder/OCR test.'
[[ "$mode" == --run-avd ]]||exit 0
: "${ANDROID_SERIAL:?Set ANDROID_SERIAL to the dedicated emulator only}"
[[ "$ANDROID_SERIAL" =~ ^emulator-[0-9]+$ ]]
ad=(adb -s "$ANDROID_SERIAL")
[[ "$("${ad[@]}" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
[[ "$("${ad[@]}" emu avd name | tr -d '\r' | head -1)" == arrow-v2-video-fixture ]]
# Refuse to place a fixture on a populated Downloads volume. Never list or inspect individual personal documents.
[[ -z "$("${ad[@]}" shell 'find /sdcard/Download -mindepth 1 -maxdepth 1 | head -1' | tr -d '\r')" ]]
dest="/sdcard/Download/$name"
"${ad[@]}" push "$work/$name" "$dest" >/dev/null
"${ad[@]}" shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$dest" >/dev/null
timeout 150 "${ad[@]}" shell am instrument -w -e videoStudyOnly true dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner | tee "$work/out"
grep -Fq 'arrow_result=PASS: local decoded frames, print recognition and explicit selection' "$work/out"
grep -Fq 'INSTRUMENTATION_CODE: -1' "$work/out"
