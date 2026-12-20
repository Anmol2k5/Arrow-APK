"""Exercise the real release signer parser without credentials or APKs."""

import subprocess
import sys
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory


SCRIPT = Path(__file__).with_name("apk-signer-fingerprint.py")
OK = "Verified using v2 scheme (APK Signature Scheme v2): true\n"
HEX = "0123456789abcdef" * 4


class SignerTest(unittest.TestCase):
    def check_log(self, log, expected=None, error=None):
        with TemporaryDirectory() as work:
            path = Path(work) / "signature.txt"
            path.write_text(log)
            result = subprocess.run(
                [sys.executable, str(SCRIPT), str(path)],
                check=False, capture_output=True, text=True,
            )
        if error:
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(result.stdout, "")
            self.assertIn(error, result.stderr)
        else:
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(result.stdout.strip(), expected)

    def test_modern_full_report(self):
        self.check_log(
            OK
            + "Verified using v3 scheme (APK Signature Scheme v3): true\n"
            + f"V2 Signer: certificate SHA-256 digest: {HEX.upper()}\n"
            + f"V3 Signer: certificate SHA-256 digest: {'a' * 64}\n",
            expected=HEX,
        )

    def test_legacy(self):
        self.check_log(OK + f"Number of signers: 1\nSigner #1 certificate SHA-256 digest: {HEX}\n", expected=HEX)

    def test_missing_v2_or_missing_digest(self):
        self.check_log(f"V2 Signer: certificate SHA-256 digest: {HEX}\n", error="v2 not verified")
        self.check_log(OK + f"V3 Signer: certificate SHA-256 digest: {HEX}\n", error="missing v2")

    def test_malformed_digest(self):
        self.check_log(OK + "V2 Signer: certificate SHA-256 digest: 010203\n", error="malformed")

    def test_duplicate_or_multiple_signer(self):
        line = f"V2 Signer: certificate SHA-256 digest: {HEX}\n"
        self.check_log(OK + line + line, error="multiple")
        self.check_log(OK + line + "Number of signers: 2\n", error="expected one")
        self.check_log(OK + line + f"Signer #2 certificate SHA-256 digest: {HEX}\n", error="multiple legacy")

    def test_conflicting_formats(self):
        self.check_log(OK + f"V2 Signer: certificate SHA-256 digest: {HEX}\n"
                       + f"Signer #1 certificate SHA-256 digest: {'f' * 64}\n", error="disagree")


if __name__ == "__main__":
    unittest.main()
