import unittest

from apk_feature_profile import AICORE_PERMISSION, validate_nano_manifest


class ProfileTests(unittest.TestCase):
    def test_base_keeps_original_min_sdk_and_no_aicore_permission(self):
        validate_nano_manifest("base", set(), "24")
        with self.assertRaisesRegex(ValueError, "AICore"):
            validate_nano_manifest("base", {AICORE_PERMISSION}, "24")
        with self.assertRaisesRegex(ValueError, "24"):
            validate_nano_manifest("base", set(), "26")

    def test_nano_requires_both_opt_in_signals(self):
        validate_nano_manifest("nano", {AICORE_PERMISSION}, "26")
        with self.assertRaisesRegex(ValueError, "AICore"):
            validate_nano_manifest("nano", set(), "26")
        with self.assertRaisesRegex(ValueError, "26"):
            validate_nano_manifest("nano", {AICORE_PERMISSION}, "24")

    def test_invalid_profile_and_sdk_fail_closed(self):
        for profile, sdk in (("", "24"), ("remote", "26"), ("nano", None), ("base", "O")):
            with self.subTest(profile=profile, sdk=sdk), self.assertRaises(ValueError):
                validate_nano_manifest(profile, set(), sdk)
