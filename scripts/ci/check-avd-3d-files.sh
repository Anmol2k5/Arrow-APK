#!/usr/bin/env bash
# Sourced only after a completely fresh install on our AVD identified by run-arrow-emulator.
# Return nonzero for any missing or invalid export, over-install or project reload.
arrow_avd_file_instrument() {
  local mode="$1" phrase="$2" log="$3"
  timeout 240 "${ad[@]}" shell am instrument -w -e profile overlay -e controlledFiles "$mode" \
    dev.arrow.ci.instrumentation/dev.arrow.ci.ArrowRunner > "$log" &&
    grep -Fq "arrow_result=PASS: $phrase" "$log" && grep -q 'INSTRUMENTATION_CODE: -1' "$log"
}
arrow_avd_check_files() {
  local out="$report/synthetic-downloads" ext n length
  arrow_avd_require_transport before-files || return
  mkdir -p "$out" "$work/doc-validator" || return
  # Never read or replace an existing shared file. These are the only three filenames
  # touched, and the driver itself only operates inside the system DocumentsUI app.
  for ext in json glb png; do
    if ! "${ad[@]}" shell "test ! -e '/sdcard/Download/Arrow-scene.$ext'"; then
      echo '::error::Expected an empty Downloads fixture; file test aborted.' >&2;return 1
    fi
  done
  arrow_avd_file_instrument save 'actual Android Files export receipts' "$report/files-export-instrumentation.txt" || return
  for ext in json glb png; do
    n="$(timeout 8 "${ad[@]}" shell stat -c %s "/sdcard/Download/Arrow-scene.$ext" | tr -d '\r')" || return
    [[ "$n" =~ ^[1-9][0-9]{0,6}$ && "$n" -le 5000000 ]] || return 1
    timeout 20 "${ad[@]}" exec-out cat "/sdcard/Download/Arrow-scene.$ext" > "$out/Arrow-scene.$ext" || return
    length="$(wc -c < "$out/Arrow-scene.$ext")" || return
    [[ "$n" -eq "$length" ]] || return 1
  done
  bash scripts/ci/fetch-locked-test-tool.sh 4e03dbdc3bc0d1342afd5d2d7ae341a7e3474502ccb872b02dbbaddaee0fdec6 \
    "$work/doc-validator.tgz" https://registry.npmjs.org/gltf-validator/-/gltf-validator-2.0.0-dev.3.10.tgz || return
  tar xzf "$work/doc-validator.tgz" -C "$work/doc-validator" package/index.js package/gltf_validator.dart.js package/LICENSE package/NOTICES || return
  node qa/universal-3d/check-document-export.cjs "$out" "$work/doc-validator/package/index.js" > "$report/files-export-validation.txt" || return
  java -Djava.awt.headless=true qa/universal-3d/CheckExportPng.java "$out/Arrow-scene.png" >> "$report/files-export-validation.txt" || return
  (cd "$out" && sha256sum Arrow-scene.json Arrow-scene.glb Arrow-scene.png > SHA256SUMS) || return
  # Same exact CI-signed x86 candidate over-install, never an older-version migration claim.
  arrow_avd_require_transport before-candidate-overinstall || return
  "${ad[@]}" install -r "$app" > "$report/candidate-overinstall.txt" || return
  arrow_avd_file_instrument reinstall 'saved scene reopened' "$report/files-reinstalled-instrumentation.txt"
}
