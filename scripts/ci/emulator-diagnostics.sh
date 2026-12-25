#!/usr/bin/env bash
# Summaries for GitHub annotations: only bounded fixture tokens, never arbitrary
# exception messages, app/window text, pixel payloads or raw device logcat.
# The synthetic instrumentation report is independently preserved for review.
arrow_avd_u3d_failure_summary() {
  local path="$1" lane="$2" stage=UNKNOWN code=UNKNOWN
  local -a stages=() errors=()
  if [[ ! -f "$path" || ! -s "$path" ]]; then
    printf '%s\n' 'NO_INSTRUMENTATION_REPORT'
    return 0
  fi
  # Read at most two records: duplicate/conflicting diagnostics fail closed.
  mapfile -t stages < <(LC_ALL=C sed -nE 's/^INSTRUMENTATION_RESULT: arrow_stage=([^\r]+)\r?$/\1/p' "$path" | head -2)
  if (("${#stages[@]}" == 1)); then
    case "$lane:${stages[0]}" in
      render:UNIVERSAL_RENDER|render:UNIVERSAL_BUDDY|render:UNIVERSAL_BUDDY_PAINT|render:UNIVERSAL_BUDDY_UNDO|files:UNIVERSAL_DOCUMENTS|files:UNIVERSAL_DOCUMENT_JSON|files:UNIVERSAL_DOCUMENT_GLB|files:UNIVERSAL_DOCUMENT_PNG|files:UNIVERSAL_DOC_PROVIDER|files:UNIVERSAL_DOC_OPEN|files:UNIVERSAL_DOC_FIRST_FRAME|files:UNIVERSAL_DOC_COMMAND|files:UNIVERSAL_DOC_EDIT_RECEIPT|files:UNIVERSAL_DOC_EDIT_FRAME|files:UNIVERSAL_DOC_MENU|files:UNIVERSAL_DOC_SHELF|files:UNIVERSAL_DOC_SAVE|files:UNIVERSAL_DOC_REOPEN|files:UNIVERSAL_DOC_REOPEN_FRAME|files:UNIVERSAL_DOC_REOPEN_PART)
        stage="${stages[0]}" ;;
    esac
  fi
  mapfile -t errors < <(LC_ALL=C sed -nE 's/^INSTRUMENTATION_RESULT: arrow_error=([^\r]+)\r?$/\1/p' "$path" | head -2)
  if (("${#errors[@]}" == 1)); then
    if [[ "${errors[0]}" =~ ^AssertionError:\ (U3D_[A-Z0-9_]{1,96})$ ]]; then
      code="${BASH_REMATCH[1]}"
    elif [[ "$lane:$stage:${errors[0]}" == 'files:UNIVERSAL_DOCUMENTS:AssertionError: Could not find Added blue box 1.' ]]; then
      # Reproduce the originally observed Files failure without publishing UI text.
      code=MISSING_BLUE_BOX_RECEIPT
    elif [[ "${errors[0]}" == 'AssertionError: Could not find '* ]]; then
      code=MISSING_EXPECTED_CONTROL
    fi
  fi
  printf '%s (%s)\n' "$stage" "$code"
}

arrow_avd_files_failure_summary() {
  local report_dir="$1" save="$1/files-export-instrumentation.txt" reinstall="$1/files-reinstalled-instrumentation.txt"
  if [[ -f "$reinstall" ]]; then
    printf 'REINSTALL: %s\n' "$(arrow_avd_u3d_failure_summary "$reinstall" files)"
  elif [[ -f "$save" ]] && grep -Fq 'arrow_result=PASS: actual Android Files export receipts' "$save" &&
      grep -q 'INSTRUMENTATION_CODE: -1' "$save"; then
    # The app's system-picker receipts passed; the failure was after them.
    printf '%s\n' 'POST_EXPORT_READBACK_VALIDATION_OR_OVERINSTALL'
  elif [[ -f "$save" ]]; then
    printf 'SAVE: %s\n' "$(arrow_avd_u3d_failure_summary "$save" files)"
  else
    printf '%s\n' 'EXPORT_NOT_STARTED'
  fi
}
