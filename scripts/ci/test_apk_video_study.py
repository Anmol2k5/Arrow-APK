import unittest
from xml.etree import ElementTree as ET
from apk_video_study import A, ACTIVITY, MARKERS, FORBIDDEN, validate_video_study


class PackagedVideoStudy(unittest.TestCase):
    def setUp(self):
        self.r = ET.fromstring('<manifest><application/></manifest>')
        self.app = self.r.find('application')
        self.node = ET.SubElement(self.app, 'activity', {A+'name': ACTIVITY,A+'exported':'false'})
        self.dex = [m+b'\x00' for m in MARKERS]

    def test_private_review_only(self):
        validate_video_study(self.r, set(), self.dex)
        for p in FORBIDDEN:
            with self.subTest(p=p), self.assertRaises(ValueError):
                validate_video_study(self.r, {p}, self.dex)

    def test_exported_alias_or_filter_rejected(self):
        alias = ET.SubElement(self.app, 'activity-alias', {A+'targetActivity':ACTIVITY})
        with self.assertRaises(ValueError): validate_video_study(self.r, set(), self.dex)
        self.app.remove(alias)
        self.node.set(A+'exported','true')
        with self.assertRaises(ValueError): validate_video_study(self.r, set(), self.dex)
        self.node.set(A+'exported','false')
        ET.SubElement(self.node, 'intent-filter')
        with self.assertRaises(ValueError): validate_video_study(self.r, set(), self.dex)

    def test_missing_marker_is_not_replaced_by_similar_name(self):
        for m in MARKERS:
            modified = [p if p != m+b'\x00' else m+b'extra\x00' for p in self.dex]
            with self.subTest(m=m), self.assertRaises(ValueError):
                validate_video_study(self.r,set(),modified)
