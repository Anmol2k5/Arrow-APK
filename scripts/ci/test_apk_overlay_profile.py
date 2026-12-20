import unittest
from xml.etree import ElementTree as ET

from apk_overlay_profile import (
    FOREGROUND, JUSTIFICATION, OVERLAY, PROPERTY, SERVICE, SPECIAL_USE, validate_overlay_manifest,
)


class OverlayProfileTests(unittest.TestCase):
    ns = '{http://schemas.android.com/apk/res/android}'

    def manifest(self, *, exported='false', stop='true', service_type='specialUse', property_value=JUSTIFICATION):
        root = ET.Element('manifest')
        service = ET.SubElement(ET.SubElement(root, 'application'), 'service', {
            self.ns + 'name': SERVICE,
            self.ns + 'exported': exported,
            self.ns + 'stopWithTask': stop,
            self.ns + 'foregroundServiceType': service_type,
        })
        ET.SubElement(service, 'property', {
            self.ns + 'name': PROPERTY,
            self.ns + 'value': property_value,
        })
        return root, service

    def test_base_and_nano_remain_overlay_free(self):
        root = ET.Element('manifest')
        for profile in ('base', 'nano'):
            validate_overlay_manifest(profile, root, {FOREGROUND})
            for permission in (OVERLAY, SPECIAL_USE):
                with self.assertRaisesRegex(ValueError, 'must not include'):
                    validate_overlay_manifest(profile, root, {permission})
            on, _ = self.manifest()
            with self.assertRaisesRegex(ValueError, 'must not include'):
                validate_overlay_manifest(profile, on, set())

    def test_exact_opt_in_manifest_and_permissions(self):
        root, _ = self.manifest()
        allowed = {OVERLAY, SPECIAL_USE, FOREGROUND}
        validate_overlay_manifest('overlay', root, allowed)
        for permission in allowed:
            with self.assertRaises(ValueError):
                validate_overlay_manifest('overlay', root, allowed - {permission})

    def test_numeric_compiled_service_flags_do_not_weaken_exact_match(self):
        allowed = {OVERLAY, SPECIAL_USE, FOREGROUND}
        for flags in ('0x40000000', '1073741824'):
            validate_overlay_manifest('overlay', self.manifest(service_type=flags)[0], allowed)
        with self.assertRaises(ValueError):
            validate_overlay_manifest('overlay', self.manifest(service_type='0x40000002')[0], allowed)

    def test_service_boundary_fails_closed(self):
        allowed = {OVERLAY, SPECIAL_USE, FOREGROUND}
        for change in ({'exported':'true'}, {'stop':'false'}, {'service_type':'specialUse|mediaPlayback'},
                       {'property_value':'unreviewed'}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                validate_overlay_manifest('overlay', self.manifest(**change)[0], allowed)
        root, service = self.manifest()
        ET.SubElement(service, 'intent-filter')
        with self.assertRaisesRegex(ValueError, 'non-discoverable'):
            validate_overlay_manifest('overlay', root, allowed)
        root, _ = self.manifest()
        ET.SubElement(root.find('application'), 'service', {
            self.ns + 'name':'other.Service', self.ns + 'foregroundServiceType':'specialUse',
        })
        with self.assertRaisesRegex(ValueError, 'exactly one'):
            validate_overlay_manifest('overlay', root, allowed)
