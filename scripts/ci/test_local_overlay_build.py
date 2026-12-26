"""Exercise local build guard rails only; these are not Android SDK/build tests."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().with_name("build-local-overlay.sh")
ROOT = SCRIPT.parents[2]


class GuardTests(unittest.TestCase):
    def run_command(self, args, env):
        return subprocess.run(["bash", str(SCRIPT), *args], cwd=ROOT, env=env,
                              capture_output=True, text=True, timeout=30)

    def test_requires_immutable_full_sha_before_writing(self):
        with tempfile.TemporaryDirectory() as d:
            output = Path(d) / "output"
            for ref in ("HEAD", "abc123", "main", "--", "0"*39):
                with self.subTest(ref=ref):
                    p = self.run_command([ref, str(output)], os.environ.copy())
                    self.assertEqual(p.returncode, 2)
                    self.assertFalse(output.exists())

    def test_local_heap_is_bounded_before_tooling_or_output(self):
        with tempfile.TemporaryDirectory() as d:
            output = Path(d) / "output"
            for raw in ("-1", "1499", "2301", "9000", "2000 -Dfoo=bar", "01500", "$(pwd)"):
                with self.subTest(raw=raw):
                    p = self.run_command(["0"*40, str(output)],
                                         dict(os.environ, ARROW_LOCAL_GRADLE_HEAP_MB=raw))
                    self.assertEqual(p.returncode, 2)
                    self.assertIn("1500..2300", p.stderr)
                    self.assertFalse(output.exists())

    def test_missing_prerequisites_dont_start_network_or_gradle(self):
        with tempfile.TemporaryDirectory() as d:
            p = self.run_command(["--check"], dict(os.environ, ANDROID_HOME=d, JAVA_HOME=d))
            self.assertEqual(p.returncode, 3)
            self.assertIn("JDK 17", p.stderr)
            self.assertIn("Android SDK: platforms/android-37/android.jar", p.stderr)
            self.assertEqual(list(Path(d).iterdir()), [])


if __name__ == "__main__":
    unittest.main()
