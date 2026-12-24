import unittest
from xml.etree import ElementTree as ET

from apk_wake_profile import MIC_FGS, NS, WAKE_SERVICE, WAKE_SETUP, validate_wake_manifest


class WakeManifestTests(unittest.TestCase):
    permissions = {MIC_FGS, 'android.permission.FOREGROUND_SERVICE',
                   'android.permission.RECORD_AUDIO', 'android.permission.POST_NOTIFICATIONS'}

    def overlay(self):
        root = ET.Element('manifest')
        app = ET.SubElement(root, 'application')
        service = ET.SubElement(app, 'service', {
            NS + 'name': WAKE_SERVICE, NS + 'exported': 'false',
            NS + 'stopWithTask': 'false', NS + 'foregroundServiceType': 'microphone',
        })
        entry = ET.SubElement(app, 'activity', {NS + 'name': WAKE_SETUP, NS + 'exported': 'false'})
        return root, app, service, entry

    def test_overlay_requires_private_typed_service_and_all_permissions(self):
        root, _, service, entry = self.overlay()
        validate_wake_manifest('overlay', root, self.permissions)
        service.set(NS + 'foregroundServiceType', '0x80')
        validate_wake_manifest('overlay', root, self.permissions)
        for missing in self.permissions:
            with self.assertRaises(ValueError):
                validate_wake_manifest('overlay', root, self.permissions - {missing})
        entry.set(NS + 'exported', 'true')
        with self.assertRaises(ValueError):
            validate_wake_manifest('overlay', root, self.permissions)

    def test_base_and_nano_are_opted_out_and_overlay_cannot_start_from_boot(self):
        root = ET.Element('manifest')
        for profile in ('base', 'nano'):
            validate_wake_manifest(profile, root, set())
            with self.assertRaises(ValueError):
                validate_wake_manifest(profile, root, {MIC_FGS})
        fresh, app, _, _ = self.overlay()
        with self.assertRaises(ValueError):
            validate_wake_manifest('nano', fresh, set())
        filter_node = ET.SubElement(ET.SubElement(app, 'receiver'), 'intent-filter')
        ET.SubElement(filter_node, 'action', {NS + 'name': 'android.intent.action.BOOT_COMPLETED'})
        with self.assertRaisesRegex(ValueError, 'boot'):
            validate_wake_manifest('overlay', fresh, self.permissions)
