#!/usr/bin/env bash
# Offline evaluation: rasterizes independently authored system icon artwork at runtime.
# These test fixtures stay outside the APK. The classifier ships licensed Material exemplars.
set -euo pipefail
cd "$(dirname "$0")/../../.."
theme="${ADWAITA_ICON_ROOT:-/usr/share/icons/Adwaita}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/classes" "$work/images"
fixtures=(
 'PROFILE status/avatar-default' 'SEARCH actions/system-search' 'BACK actions/go-previous' 'CLOSE ui/window-close'
 'ADD actions/list-add' 'PAUSE actions/media-playback-pause' 'PLAY actions/media-playback-start'
 'SAVE actions/document-save' 'DELETE actions/edit-delete' 'UNKNOWN actions/edit-copy'
 'SEND actions/mail-send' 'HOME actions/go-home' 'MENU actions/open-menu'
 'MORE actions/view-more' 'MORE actions/view-more-horizontal' 'MICROPHONE devices/audio-input-microphone'
 'UNKNOWN status/microphone-disabled' 'UNKNOWN actions/list-remove' 'UNKNOWN actions/edit-find-replace'
 'UNKNOWN status/dialog-information'
 'NEXT actions/media-skip-forward' 'PREVIOUS actions/media-skip-backward'
 'FULLSCREEN actions/view-fullscreen' 'EDIT actions/document-edit'
 'UNKNOWN actions/edit-paste' 'UNKNOWN actions/edit-cut' 'UNKNOWN actions/go-down'
 'REFRESH actions/view-refresh' 'UNKNOWN ui/checkbox-checked' 'UNKNOWN ui/radio'
)
raster() {
 local f="$1" output="$2"
 if command -v rsvg-convert >/dev/null;then
   rsvg-convert -w 64 -h 64 -o "$output" "$f"
 elif command -v inkscape >/dev/null;then
   inkscape "$f" --export-width=64 --export-height=64 --export-filename="$output" >/dev/null 2>&1
 else echo "Install librsvg2-bin or inkscape to evaluate image fixtures." >&2; exit 2; fi
}
for spec in "${fixtures[@]}";do
 read -r label icon <<< "$spec"
 f=''
 for dir in symbolic scalable;do
   [[ ! -f "$theme/$dir/$icon-symbolic.svg" ]] || { f="$theme/$dir/$icon-symbolic.svg"; break; }
 done
 [[ -n "$f" ]] || { echo "Missing real fixture: $icon. Install adwaita-icon-theme." >&2; exit 2; }
 # Many SVGs have no explicit background. Flatten onto white before dark inversion.
 raster "$f" "$work/images/$label-${icon##*/}.png"
done
javac=(java -m jdk.compiler/com.sun.tools.javac.Main)
if command -v javac >/dev/null; then javac=(javac);fi
"${javac[@]}" -source 17 -target 17 -d "$work/classes" phone-guide/src/dev/arrow/phone/{IconPerception,IconExemplars,ScreenReadRevision}.java phone-guide/tests/icon-perception/{Corpus,Guards}.java
java -ea -cp "$work/classes" dev.arrow.phone.Guards
java -Djava.awt.headless=true -ea -cp "$work/classes" dev.arrow.phone.Corpus "$work"/images/*.png

if [[ "${ARROW_ICON_MUTED_CORPUS:-1}" != 0 ]];then
 echo "Independent muted controls: offset square/rectangular hit areas, light/dark at 18/24/42 pixels:"
 java -Djava.awt.headless=true -Dicon.mutedCorpus=true -ea -cp "$work/classes" dev.arrow.phone.Corpus "$work"/images/*.png
fi

if [[ -n "${ARROW_ICON_ANDROID_PLATFORM:-}" ]];then
 mkdir -p "$work/sdk-vectors" "$work/sdk-images"
 python3 phone-guide/tests/icon-perception/android-fixtures.py "$ARROW_ICON_ANDROID_PLATFORM" "$work/sdk-vectors"
 for svg in "$work"/sdk-vectors/*.svg;do
   n="${svg##*/}"; raster "$svg" "$work/sdk-images/${n%.svg}.png"
 done
 echo "Independent Android SDK platform vector evaluation:"
 java -Djava.awt.headless=true -Dicon.expectedPositive=16 -ea -cp "$work/classes" dev.arrow.phone.Corpus "$work"/sdk-images/*.png
 if [[ "${ARROW_ICON_MUTED_CORPUS:-1}" != 0 ]];then
  java -Djava.awt.headless=true -Dicon.expectedPositive=16 -Dicon.mutedCorpus=true -ea -cp "$work/classes" dev.arrow.phone.Corpus "$work"/sdk-images/*.png
 fi
fi

if [[ -n "${ARROW_ICON_PACKAGE:-}" ]];then
 python3 phone-guide/tests/icon-perception/build_exemplars.py "$ARROW_ICON_PACKAGE" "$work/sharp"
 echo "Material sharp style evaluation (related to reference artwork):"
 java -Djava.awt.headless=true -Dicon.requireCoverage=true -ea -cp "$work/classes" dev.arrow.phone.Corpus "$work"/sharp/*.png
fi
