#!/usr/bin/env bash
# Loaded only for the disposable, name-verified Arrow CI emulator. No raw logcat,
# account/device inventory, process command lines, screen or phone data.
# Requires: adb serial (ad[]), emulator_pid, report, work; caller handles failures.
arrow_avd_transport_state() {
  local state boot name
  kill -0 "$emulator_pid" 2>/dev/null || { echo process-exited; return; }
  state="$(timeout 3 "${ad[@]}" get-state 2>/dev/null | tr -d '\r' || true)"
  [[ "$state" == device ]] || { echo adb-unavailable; return; }
  # A reused serial must never be accepted after transport disappears.
  name="$(timeout 3 "${ad[@]}" emu avd name 2>/dev/null | tr -d '\r' | head -1 || true)"
  [[ "$name" == arrow-ci ]] || { echo identity-unconfirmed; return; }
  boot="$(timeout 3 "${ad[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  [[ "$boot" == 1 ]] || { echo guest-unresponsive; return; }
  echo ready
}
arrow_avd_host_sample() {
  local phase="$1" state="$2"
  {
    printf '\nphase=%s;utc=%s;transport=%s\n' "$phase" "$(date -u +%FT%TZ)" "$state"
    # Only quota/pressure and host resource summaries; no mounts or host account names.
    awk '/^(MemTotal:|MemAvailable:|SwapFree:)/ {print}' /proc/meminfo || true
    df -Pk "$work" 2>/dev/null | awk 'NR==2 {print "scratch_available_kib=" $4}' || true
    if [[ -r /sys/fs/cgroup/memory.events ]]; then
      awk '/^(high|oom|oom_kill) / {print "cgroup_" $1 "=" $2}' /sys/fs/cgroup/memory.events || true
    fi
    if [[ -r "/proc/$emulator_pid/status" ]]; then
      awk '/^(State:|VmRSS:|VmPeak:|Threads:)/ {print "emulator_" $0}' "/proc/$emulator_pid/status" || true
    fi
  } >> "$report/avd-transport.txt"
}
arrow_avd_require_transport() {
  local phase="$1" state until=$((SECONDS+${ARROW_AVD_RECOVERY_SECONDS:-35}))
  while :; do
    state="$(arrow_avd_transport_state)"
    if [[ "$state" == ready ]]; then arrow_avd_host_sample "$phase" "$state"; return 0; fi
    [[ "$state" != process-exited && $SECONDS -lt $until ]] || break
    sleep 2
  done
  arrow_avd_host_sample "$phase" "$state"
  echo "::error::Temporary Arrow AVD unavailable at $phase ($state); remaining device checks were not run. See avd-transport.txt and emulator.log." >&2
  return 4
}
