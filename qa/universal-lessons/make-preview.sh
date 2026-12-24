#!/usr/bin/env bash
set -eu
# Usage: make-preview.sh path/to/locked-android-json.jar output.png
root="$(cd "$(dirname "$0")/../.." && pwd)"
jar="$(realpath "$1")"; out="$(realpath -m "$2")"
echo "dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79  $jar" | sha256sum --check --status
work="$(mktemp -d)"; trap 'rm -rf -- "$work"' EXIT
cd "$root/mobile"
node --input-type=module - "$work" <<'NODE'
import fs from 'node:fs';
import {universalLessonIds,getUniversalLesson} from './src/universalLessons.ts';
import {scienceLessonIds} from './src/universalScience.ts';
for(const id of [...universalLessonIds,...scienceLessonIds])fs.writeFileSync(process.argv[2]+'/'+id+'.json',JSON.stringify(getUniversalLesson(id)));
NODE
cd "$root"; pkg=mobile/modules/arrow-drawing-board/android/src/main/java/dev/arrow/apk/drawing
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$jar" -d "$work" "$pkg"/{UniversalPrepared,UniversalOrbit,UniversalMatrices,UniversalGlb,UniversalGeometry,UniversalMotion,UniversalSoftware}.java qa/universal-lessons/Preview.java
java -Djava.awt.headless=true -cp "$jar:$work" dev.arrow.apk.drawing.Preview "$work" "$out"
