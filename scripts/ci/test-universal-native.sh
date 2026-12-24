#!/usr/bin/env bash
# Host checks independent of Android emulation. Does not report GPU or physical-device proof.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$root"
work="$(mktemp -d)"; trap 'rm -rf -- "$work"' EXIT
json="${1:?supply the locked Android JSON test jar}"
echo "dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79  $json" | sha256sum --check --status
src=mobile/modules/arrow-drawing-board/android/src
pkg=dev/arrow/apk/drawing
compiler=(java -m jdk.compiler/com.sun.tools.javac.Main)
if command -v javac >/dev/null; then compiler=(javac); fi
"${compiler[@]}" -source 17 -target 17 -cp "$json" -d "$work/classes" \
  "$src/main/java/$pkg"/{UniversalGeometry,UniversalGlb,UniversalAssetGuard,UniversalOrbit,UniversalMotion,UniversalMatrices,UniversalPrepared,UniversalSoftware}.java \
  "$src/test/java/$pkg"/{UniversalGeometrySelfTest,UniversalAssetGuardSelfTest,UniversalOrbitSelfTest,UniversalMotionSelfTest,UniversalPixelsSelfTest}.java qa/universal-3d/ShowcasePixels.java
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalGeometrySelfTest "$work/export.glb"
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalAssetGuardSelfTest
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalOrbitSelfTest
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalMotionSelfTest
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalPixelsSelfTest
mkdir "$work/showcase-fixtures"
evidence="${2:-$work/evidence}"
mkdir -p "$evidence"
node --input-type=module - "$work/showcase-fixtures" <<'NODE'
import {writeFileSync} from 'node:fs';
import {join} from 'node:path';
import {getUniversalLesson,universalLessonIds} from './mobile/src/universalLessons.ts';
import {scienceLessonIds} from './mobile/src/universalScience.ts';
for (const id of [...universalLessonIds,...scienceLessonIds]) {
  const scene=getUniversalLesson(id); if(!scene) throw Error('Missing showcase: '+id);
  writeFileSync(join(process.argv[2],id+'.json'),JSON.stringify(scene));
}
NODE
java -Djava.awt.headless=true -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.ShowcasePixels "$work/showcase-fixtures" "$evidence"
# Pinned test-only upstream Khronos validator. Extract fixed members, never run package lifecycle scripts.
bash scripts/ci/fetch-locked-test-tool.sh 4e03dbdc3bc0d1342afd5d2d7ae341a7e3474502ccb872b02dbbaddaee0fdec6 \
  "$work/gltf-validator.tgz" https://registry.npmjs.org/gltf-validator/-/gltf-validator-2.0.0-dev.3.10.tgz
tar xzf "$work/gltf-validator.tgz" -C "$work" package/index.js package/gltf_validator.dart.js package/LICENSE package/NOTICES
node - "$work/package/index.js" "$work/export.glb" "$evidence"/*.glb <<'NODE'
const fs = require('node:fs'), validator = require(process.argv[2]);
Promise.all(process.argv.slice(3).map(path=>validator.validateBytes(new Uint8Array(fs.readFileSync(path)), {
  format:'glb', maxIssues:100,
  externalResourceFunction:async()=>{throw new Error('External resources forbidden');},
}).then(result=>{
  console.log('Khronos GLB validator:',require('node:path').basename(path), result.validatorVersion,'errors:',result.issues.numErrors,'warnings:',result.issues.numWarnings);
  if(result.issues.numErrors){console.error(result.issues.messages.map(i=>i.code).join(', '));process.exitCode=1;}
})) ).catch(e=>{console.error(e.message);process.exitCode=1;});
NODE
