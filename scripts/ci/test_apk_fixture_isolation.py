import unittest
from apk_fixture_isolation import DRIVERS, verify_fixture_isolation


class FixtureIsolationTests(unittest.TestCase):
    def test_release_rejects_any_test_driver(self):
        verify_fixture_isolation([b'production'], 'arm64-v8a')
        for marker in DRIVERS:
            with self.subTest(marker=marker), self.assertRaises(ValueError):
                verify_fixture_isolation([b'production', marker], 'arm64-v8a')

    def test_emulator_requires_every_driver(self):
        verify_fixture_isolation(list(DRIVERS), 'x86_64')
        for marker in DRIVERS:
            with self.subTest(marker=marker), self.assertRaises(ValueError):
                verify_fixture_isolation([d for d in DRIVERS if d != marker], 'x86_64')

    def test_unknown_abi_rejected(self):
        with self.assertRaises(ValueError):
            verify_fixture_isolation([], 'arm')
