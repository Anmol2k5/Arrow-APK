"""Offline tests for the CI byte lock. No credentials and no external network."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).with_name("fetch-locked-test-tool.sh")


class PinnedFetchTest(unittest.TestCase):
    def setUp(self):
        lifetime = tempfile.TemporaryDirectory()
        self.addCleanup(lifetime.cleanup)
        self.tmp = Path(lifetime.name)
        self.sha = hashlib.sha256(b"exact").hexdigest()
        self.dest = self.tmp / "output"
        self.cache = self.tmp / "cached"
        self.env = {**os.environ, "ARROW_TEST_TOOL_CACHE": str(self.cache),
                    "PATH": str(self.tmp) + os.pathsep + os.environ["PATH"]}
        curl = self.tmp / "curl"
        curl.write_text("""#!/bin/bash
set -eu
echo called >> "$ARROW_TEST_TOOL_CACHE/calls"
for url in "$@"; do
  case "$url" in
    https://throttled) exit 22 ;;
    https://wrong) payload=corrupt ;;
    https://good) payload=exact ;;
  esac
done
printf '%s' "${payload:?}" > "${!#}"
""")
        curl.chmod(0o755)

    def fetch(self, *urls):
        return subprocess.run(["bash", str(SCRIPT), self.sha, self.dest, *urls],
                              env=self.env, capture_output=True).returncode

    def test_throttle_then_verified_fallback_and_cache_hit(self):
        self.assertEqual(self.fetch("https://throttled", "https://good"), 0)
        self.assertEqual(self.dest.read_bytes(), b"exact")
        self.dest.unlink()
        self.assertEqual(self.fetch("https://throttled"), 0)
        self.assertEqual((self.cache / "calls").read_text().count("called"), 2)
        self.assertEqual(self.dest.read_bytes(), b"exact")

    def test_tampered_cached_bytes_are_not_reused(self):
        self.cache.mkdir()
        (self.cache / self.sha).write_bytes(b"changed")
        self.assertEqual(self.fetch("https://good"), 0)
        self.assertEqual(self.dest.read_bytes(), b"exact")

    def test_unexpected_digest_stops_without_publication(self):
        self.assertNotEqual(self.fetch("https://wrong", "https://good"), 0)
        self.assertFalse(self.dest.exists())
        self.assertFalse((self.cache / self.sha).exists())
        self.assertEqual((self.cache / "calls").read_text().count("called"), 1)

    def test_all_sources_down_remains_failure(self):
        self.assertNotEqual(self.fetch("https://throttled"), 0)
        self.assertFalse(self.dest.exists())

    def test_plain_http_not_allowed(self):
        self.assertNotEqual(self.fetch("http://good"), 0)
        self.assertFalse(self.dest.exists())
