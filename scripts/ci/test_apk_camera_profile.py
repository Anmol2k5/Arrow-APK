import unittest
from xml.etree import ElementTree as ET

from apk_camera_profile import CAMERA, CAMERA_SERVICE, FRONT, NS, validate_camera_manifest


class CameraManifestTests(unittest.TestCase):
    def setUp(self):
        self.root = ET.Element('manifest')
        self.feature = ET.SubElement(self.root, 'uses-feature', {
            NS + 'name': 'android.hardware.camera.front', NS + 'required': 'false',
        })
        self.app = ET.SubElement(self.root, 'application')
        self.activity = ET.SubElement(self.app, 'activity', {
            NS + 'name': FRONT, NS + 'exported': 'false',
        })

    def test_valid_front_camera_has_no_background_permission(self):
        validate_camera_manifest(self.root, {CAMERA})
        for permissions in (set(), {CAMERA, CAMERA_SERVICE}):
            with self.assertRaisesRegex(ValueError, 'runtime permission'):
                validate_camera_manifest(self.root, permissions)

    def test_checks_export_filters_alias_and_optional_hardware(self):
        for tag, attributes in [
            ('activity-alias', {NS + 'targetActivity': FRONT, NS + 'exported': 'true'}),
            ('activity', {NS + 'name': FRONT, NS + 'exported': 'true'}),
        ]:
            node = ET.SubElement(self.app, tag, attributes)
            with self.assertRaises(ValueError):
                validate_camera_manifest(self.root, {CAMERA})
            self.app.remove(node)
        self.activity.set(NS + 'exported', 'true')
        with self.assertRaisesRegex(ValueError, 'private'):
            validate_camera_manifest(self.root, {CAMERA})
        self.activity.set(NS + 'exported', 'false')
        filter_node = ET.SubElement(self.activity, 'intent-filter')
        with self.assertRaisesRegex(ValueError, 'non-discoverable'):
            validate_camera_manifest(self.root, {CAMERA})
        self.activity.remove(filter_node)
        self.feature.set(NS + 'required', 'true')
        with self.assertRaisesRegex(ValueError, 'optional'):
            validate_camera_manifest(self.root, {CAMERA})

    def test_rejects_symbolic_decimal_and_combined_camera_service(self):
        service = ET.SubElement(self.app, 'service')
        for flags in ('camera', 'camera|microphone', '0xc0', '64'):
            service.set(NS + 'foregroundServiceType', flags)
            with self.assertRaisesRegex(ValueError, 'service'):
                validate_camera_manifest(self.root, {CAMERA})
        service.set(NS + 'foregroundServiceType', 'microphone')
        validate_camera_manifest(self.root, {CAMERA})
