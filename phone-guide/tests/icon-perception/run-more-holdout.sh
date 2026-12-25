#!/usr/bin/env bash
# Test-only independently authored artwork from an installed KDE Breeze theme.
# Baseline and candidate use the same predeclared fixture set.
set -euo pipefail
cd "$(dirname "$0")/../../.."
baseline="${1:?Supply a baseline commit}"
theme="${BREEZE_ICON_ROOT:-/usr/share/icons/breeze}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/images" "$work/before" "$work/after" "$work/source"
fixtures=(
 'MORE 22/overflow-menu' 'MORE 24/overflow-menu' 'MORE 32/overflow-menu'
 'NOT_MORE 22/drag-surface' 'NOT_MORE 24/format-list-unordered'
 'NOT_MORE 22/view-list-icons' 'NOT_MORE 24/view-list-details'
 'NOT_MORE 22/handle-move' 'NOT_MORE 22/overflow-menu-left' 'NOT_MORE 24/overflow-menu-right'
 'NOT_MORE 32/dialog-messages' 'NOT_MORE 16/media-playback-pause'
)
for spec in "${fixtures[@]}"; do
 read -r label rel <<< "$spec"
 src="$theme/actions/$rel.svg"
 [[ -f "$src" ]] || { echo "Missing holdout fixture $src (install KDE Breeze icon theme)" >&2; exit 2; }
 dst="$work/images/$label-${rel/\//-}.png"
 if command -v rsvg-convert >/dev/null;then
    rsvg-convert -w 64 -h 64 -o "$dst" "$src"
 elif command -v inkscape >/dev/null;then
    inkscape "$src" --export-width=64 --export-height=64 --export-filename="$dst" >/dev/null 2>&1
 else echo "Install a supported SVG renderer" >&2; exit 2; fi
done
git show "$baseline:phone-guide/src/dev/arrow/phone/IconPerception.java" > "$work/source/IconPerception.java"
git show "$baseline:phone-guide/src/dev/arrow/phone/IconExemplars.java" > "$work/source/IconExemplars.java"
javac=(java -m jdk.compiler/com.sun.tools.javac.Main)
if command -v javac >/dev/null;then javac=(javac);fi
fixture=phone-guide/tests/icon-perception/MoreHoldout.java
"${javac[@]}" -source 17 -target 17 -d "$work/before" "$work/source"/{IconPerception,IconExemplars}.java "$fixture"
"${javac[@]}" -source 17 -target 17 -d "$work/after" phone-guide/src/dev/arrow/phone/{IconPerception,IconExemplars}.java "$fixture"
for kind in before after;do
 java -ea -Djava.awt.headless=true -cp "$work/$kind" dev.arrow.phone.MoreHoldout "$work"/images/*.png > "$work/$kind.txt"
done
python3 - "$work" <<'PY2'
from pathlib import Path
import sys
p=Path(sys.argv[1])
data=[]
for kind in ("before","after"):
 rows=[line.split("|") for line in (p/(kind+".txt")).read_text().splitlines()]
 data.append({(name,variant,expected):actual for name,variant,expected,actual in rows})
a,b=data
assert set(a)==set(b)
for flavor in ("strong","muted"):
 keys=[k for k in b if k[1].endswith(flavor)]
 n=[k for k in keys if k[2]=="MORE"]
 z=[k for k in keys if k[2]!="MORE"]
 for label,result in zip(("before","after"),(a,b)):
  corr=sum(result[k]=="MORE" for k in n)
  wrong=sum(result[k] not in ("MORE","UNKNOWN") for k in n)
  false=sum(result[k]=="MORE" for k in z)
  print(f"{flavor} {label}: MORE {corr}/{len(n)}; wrong positive class {wrong}; NOT_MORE safe {len(z)-false}/{len(z)}")
 for k in sorted(keys):
  print(f"{k[0]} {k[1]}: {a[k]} -> {b[k]}")
assert all(b[k]!="MORE" for k in b if k[2]=="NOT_MORE"),"False overflow in held-out negative"
assert all(b[k] in ("MORE","UNKNOWN") for k in b if k[2]=="MORE"),"Wrong held-out positive class"
assert all(a[k]==b[k] or b[k]=="UNKNOWN" or (k[2]=="MORE" and b[k]=="MORE") for k in b),"Unexpected new label on a holdout confounder"
PY2
