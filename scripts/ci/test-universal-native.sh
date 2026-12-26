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
  "$src/main/java/$pkg"/{UniversalGeometry,UniversalGlb,UniversalAssetGuard,UniversalOrbit,UniversalMotion,UniversalMatrices,UniversalPrepared,UniversalPresentation,SceneShelfFile,UniversalSoftware}.java \
  "$src/test/java/$pkg"/{UniversalGeometrySelfTest,UniversalAssetGuardSelfTest,UniversalOrbitSelfTest,UniversalMotionSelfTest,UniversalPixelsSelfTest,UniversalPresentationSelfTest,SceneShelfFileSelfTest}.java qa/universal-3d/ShowcasePixels.java \
  qa/emulator-target/UniversalRenderProbeScene.java qa/universal-3d/RenderProbeSceneTest.java
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalPresentationSelfTest
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.SceneShelfFileSelfTest
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.RenderProbeSceneTest
java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalGeometrySelfTest "$work/export.glb"
ARROW_TEST_PALETTE_GLB="$work/palette.glb" java -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.UniversalAssetGuardSelfTest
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
node qa/universal-3d/editor-evidence.mjs "$json" "$evidence/edit-transactions"
node qa/universal-3d/append-mechanism-fixtures.mjs "$work/showcase-fixtures"
java -Djava.awt.headless=true -ea -cp "$work/classes:$json" dev.arrow.apk.drawing.ShowcasePixels "$work/showcase-fixtures" "$evidence"
# Pinned test-only upstream Khronos validator. Extract fixed members, never run package lifecycle scripts.
bash scripts/ci/fetch-locked-test-tool.sh 4e03dbdc3bc0d1342afd5d2d7ae341a7e3474502ccb872b02dbbaddaee0fdec6 \
  "$work/gltf-validator.tgz" https://registry.npmjs.org/gltf-validator/-/gltf-validator-2.0.0-dev.3.10.tgz
tar xzf "$work/gltf-validator.tgz" -C "$work" package/index.js package/gltf_validator.dart.js package/LICENSE package/NOTICES
node - "$work/package/index.js" "$work/palette.glb" "$work/export.glb" "$evidence"/*.glb "$evidence"/edit-transactions/*.glb "$src/main/assets/catalog/joint-animation.gltf" <<'NODE'
const fs = require('node:fs'), validator = require(process.argv[2]);
Promise.all(process.argv.slice(3).map(path=>validator.validateBytes(new Uint8Array(fs.readFileSync(path)), {
  format:path.endsWith('.gltf')?'gltf':'glb', maxIssues:100,
  externalResourceFunction:async()=>{throw new Error('External resources forbidden');},
}).then(result=>{
  console.log('Khronos GLB validator:',require('node:path').basename(path), result.validatorVersion,'errors:',result.issues.numErrors,'warnings:',result.issues.numWarnings);
  // This test-only validator predates Basis support. Its two exact MIME warnings on our
  // palette asset must coexist with a *real* Khronos KTX validation/transcode below.
  const palette=require('node:path').basename(path)==='palette.glb';
  const expected=new Set(['VALUE_NOT_IN_LIST:/images/0/mimeType','IMAGE_UNRECOGNIZED_FORMAT:/images/0']);
  const warnings=result.issues.messages.filter(i=>i.severity===1);
  const unexpected=warnings.filter(i=>!palette||!expected.has(i.code+':'+i.pointer));
  if(result.issues.numErrors||unexpected.length||(!palette&&result.issues.numWarnings)){console.error(result.issues.messages.map(i=>i.code).join(', '));process.exitCode=1;}
})) ).catch(e=>{console.error(e.message);process.exitCode=1;});
NODE

if [[ "$(uname -s)/$(uname -m)" == Linux/x86_64 ]]; then
  # Test tool only. Extract in temporary directory; never install into the OS or package in Arrow.
  bash scripts/ci/fetch-locked-test-tool.sh ca635ed489d8bf54fac8d7687056c651193de0740830a7738cc034adc63e3027 \
    "$work/ktx.deb" https://github.com/KhronosGroup/KTX-Software/releases/download/v4.4.2/KTX-Software-4.4.2-Linux-x86_64.deb
  dpkg-deb -x "$work/ktx.deb" "$work/ktx"
  PATH="$work/ktx/usr/bin:$PATH" LD_LIBRARY_PATH="$work/ktx/usr/lib:${LD_LIBRARY_PATH:-}" python3 qa/universal-3d/check_ktx_palette.py "$work/palette.glb"
elif command -v ktx >/dev/null; then
  python3 qa/universal-3d/check_ktx_palette.py "$work/palette.glb"
else
  echo "KTX conformance tool required for compressed-texture evidence (pinned Linux CI supplies it)." >&2; exit 1
fi
