import io
import unittest
from zipfile import ZipFile
from apk_secret_guard import verify_no_obvious_secrets


def check(path, body):
    stream = io.BytesIO()
    with ZipFile(stream, "w") as z: z.writestr(path, body)
    with ZipFile(stream) as z: verify_no_obvious_secrets(z)


class EmbeddedSecretTests(unittest.TestCase):
    def test_does_not_match_key_type_strings_or_short_prefixes(self):
        check("lib/arm64-v8a/libx.so", b"-----BEGIN PRIVATE KEY-----\0sk-proj-example")

    def test_rejects_private_file_even_if_empty(self):
        with self.assertRaisesRegex(ValueError, "credential-like"):
            check("assets/test.keystore", b"")

    def test_rejects_actual_private_key_envelope_shape(self):
        with self.assertRaisesRegex(ValueError, "withheld"):
            check("assets/data.dat", b"-----BEGIN RSA PRIVATE KEY-----\n" + b"X" * 70)

    def test_token_split_across_boundary_is_detected_without_logging(self):
        fake = b"sk-proj-" + b"Y" * 80
        with self.assertRaises(ValueError) as captured:
            check("assets/index.android.bundle", b"\0"*(1024*1024-4) + fake)
        self.assertNotIn("YYYY", str(captured.exception))
