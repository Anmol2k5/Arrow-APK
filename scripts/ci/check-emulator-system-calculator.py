"""Real preinstalled calculator check, never the separate synthetic companion.
Runs only on a named emulator with exactly one reviewed system calculator. Does not install a substitute.
Maestro drives keypad, not Arrow. Skip=77 is not evidence of product verification."""
import os
from pathlib import Path
import re
import subprocess
import sys

APPROVED = ("com.android.calculator2", "com.google.android.calculator")


def main():
    serial = os.environ.get("ANDROID_SERIAL", "")
    if not serial:
        attached = [line.split()[0] for line in subprocess.check_output(["adb", "devices"], text=True).splitlines()[1:]
                    if line.split()[1:] == ["device"]]
        if len(attached) == 1:
            serial = attached[0]
    if not re.fullmatch(r"emulator-\d+", serial):
        raise SystemExit("Refusing non-emulator or ambiguous target")
    def adb(*args):
        return subprocess.check_output(["adb", "-s", serial, "shell", *args], text=True).strip()
    if adb("getprop", "ro.kernel.qemu") != "1":
        raise SystemExit("Not an Android emulator")
    installed = set(adb("pm", "list", "packages", "-s").splitlines())
    candidates = [p for p in APPROVED if "package:" + p in installed]
    if len(candidates) != 1:
        print("NOT RUN: independent preinstalled system calculator unavailable or ambiguous.", flush=True)
        return 77
    package = candidates[0]
    print("Independent preinstalled calculator:", package, flush=True)
    path = Path(__file__).resolve().parents[2] / ".maestro/arrow-system-calculator.yaml"
    return subprocess.run(["maestro", "--device", serial, "test", "-e", "CALC_PACKAGE=" + package, str(path)],
                          check=False).returncode

if __name__ == "__main__":
    sys.exit(main())
