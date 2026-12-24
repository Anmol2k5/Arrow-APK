"""Host-only contract for reporting lost AVD transport. Not an Android run."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class AvdTransportTest(unittest.TestCase):
    def probe(self, wanted, rc, *, alive=True, state="device", name="arrow-ci", boot="1"):
        with tempfile.TemporaryDirectory() as directory:
            directory = Path(directory)
            adb = directory / "adb"
            adb.write_text("""#!/usr/bin/env bash
[ "$1" = -s ] && [ "$2" = emulator-5566 ] || exit 3
shift 2
case "$*" in
  get-state) printf '%s\\r\\n' "$STATE";;
  'emu avd name') printf '%s\\r\\nOK\\r\\n' "$NAME";;
  'shell getprop sys.boot_completed') printf '%s\\r\\n' "$BOOT";;
  *) echo UNEXPECTED >> "$WORK/bad"; exit 4;;
esac
""")
            adb.chmod(0o700)
            script = Path(__file__).resolve().with_name("emulator-transport.sh")
            p = subprocess.run(["bash", "-c", '''set -Eeuo pipefail
source "$1"
ad=("$WORK/adb" -s emulator-5566)
report="$WORK"; work="$WORK"; emulator_pid=$$
if [[ "$ALIVE" != yes ]]; then
  (exit 0) & emulator_pid=$!; wait "$emulator_pid"
fi
ARROW_AVD_RECOVERY_SECONDS=0 arrow_avd_require_transport synthetic
''', "test", str(script)], capture_output=True, text=True, timeout=20, env={
                **os.environ, "ALIVE": "yes" if alive else "no", "WORK": str(directory),
                "STATE": state, "NAME": name, "BOOT": boot,
            })
            self.assertEqual(p.returncode, rc, p.stderr)
            self.assertIn("transport=" + wanted, (directory / "avd-transport.txt").read_text())
            self.assertEqual("not run" in p.stderr, rc != 0)
            self.assertFalse((directory / "bad").exists())

    def test_booted_verified_avd(self):
        self.probe("ready", 0)

    def test_dead_qemu_is_not_product_failure(self):
        self.probe("process-exited", 4, alive=False)

    def test_lost_adb_is_not_feature_pass(self):
        self.probe("adb-unavailable", 4, state="offline")

    def test_reused_serial_is_not_authorized(self):
        self.probe("identity-unconfirmed", 4, name="some-other-avd")

    def test_unresponsive_guest_is_not_ready(self):
        self.probe("guest-unresponsive", 4, boot="")


if __name__ == "__main__":
    unittest.main()
