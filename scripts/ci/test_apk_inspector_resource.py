"""Release-resource resolution must use the APK's runtime service binding."""

import runpy
import unittest
from pathlib import Path


resolve = runpy.run_path(str(Path(__file__).with_name("apk-inspector-resource.py")))
resource_id = resolve["resource_id"]
resource_path = resolve["resource_path"]
MANIFEST = """
N: android=http://schemas.android.com/apk/res/android (line=1)
  E: manifest (line=1)
      E: application (line=9)
          E: service (line=10)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="dev.arrow.apk.BluetoothSettingsObserver" (Raw: "dev.arrow.apk.BluetoothSettingsObserver")
              E: meta-data (line=11)
                A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.accessibilityservice" (Raw: "android.accessibilityservice")
                A: http://schemas.android.com/apk/res/android:resource(0x01010025)=@0x7f020000
"""
TABLE = """
Binary APK
Package name=com.arrowcompanion.apk id=7f
  type xml id=02 entryCount=2
    resource 0x7f020000 xml/0_resource_name_obfuscated
      () (file) res/Jh.xml type=XML
    resource 0x7f020001 xml/arrow_settings_inspector_service
      () (file) res/decoy.xml type=XML
"""


class InspectorResourceTest(unittest.TestCase):
    def test_renamed_entry_and_path_matches_compiled_reference_not_name(self):
        self.assertEqual(resource_path(TABLE, resource_id(MANIFEST), ["res/Jh.xml", "res/decoy.xml"]), "res/Jh.xml")

    def test_rejects_reference_for_wrong_service_or_meta_name(self):
        for before, after in [
            ("BluetoothSettingsObserver", "UnrelatedObserver"),
            ('"android.accessibilityservice"', '"unrelated.metadata"'),
        ]:
            with self.subTest(after=after), self.assertRaises(ValueError):
                resource_id(MANIFEST.replace(before, after))

    def test_rejects_missing_and_literal_references(self):
        for replacement in ['"not-a-resource"', '"@0x7f020000"', 'true', '@0xnot_a_hex']:
            with self.subTest(replacement=replacement), self.assertRaises(ValueError):
                resource_id(MANIFEST.replace('@0x7f020000', replacement))

    def test_rejects_conflicting_configured_variants(self):
        other = "      (night) (file) res/night.xml type=XML"
        with self.assertRaisesRegex(ValueError, "configuration-dependent"):
            resource_path(TABLE.replace("type=XML\n    resource", "type=XML\n" + other + "\n    resource"),
                          0x7f020000, ["res/Jh.xml", "res/night.xml"])

    def test_rejects_missing_archive_entry_duplicate_and_path_traversal(self):
        for table, files in [
            (TABLE, []), (TABLE, ["res/Jh.xml", "res/Jh.xml"]),
            (TABLE.replace("res/Jh.xml", "res/../outside.xml"), ["res/../outside.xml"]),
        ]:
            with self.subTest(files=files), self.assertRaises(ValueError):
                resource_path(table, 0x7f020000, files)

    def test_rejects_reference_to_non_xml_or_wrong_package(self):
        for table in [
            TABLE.replace("xml/0_resource_name_obfuscated", "string/0_resource_name_obfuscated"),
            TABLE.replace("name=com.arrowcompanion.apk", "name=com.example.other"),
        ]:
            with self.assertRaises(ValueError):
                resource_path(table, 0x7f020000, ["res/Jh.xml"])


if __name__ == "__main__":
    unittest.main()
