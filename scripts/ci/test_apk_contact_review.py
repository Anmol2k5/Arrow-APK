import unittest
from xml.etree import ElementTree as ET
from apk_contact_review import validate_contact_review,A,ACTIVITY,FORBIDDEN


class ContactReviewBoundary(unittest.TestCase):
    def setUp(self):
        self.root=ET.fromstring('<manifest><application/></manifest>')
        self.app=self.root.find('application')
        self.n=ET.SubElement(self.app,'activity',{A+'name':ACTIVITY,A+'exported':'false',A+'excludeFromRecents':'true',A+'taskAffinity':''})

    def test_no_direct_contacts_or_telephony_authority(self):
        validate_contact_review(self.root,set())
        for p in FORBIDDEN:
            with self.subTest(p=p),self.assertRaises(ValueError): validate_contact_review(self.root,{p})

    def test_manifest_and_task_privacy(self):
        for name in ('exported','excludeFromRecents','taskAffinity'):
            old=self.n.attrib.pop(A+name)
            with self.subTest(missing=name),self.assertRaises(ValueError): validate_contact_review(self.root,set())
            self.n.set(A+name,old)
        alias=ET.SubElement(self.app,'activity-alias',{A+'targetActivity':ACTIVITY})
        with self.assertRaises(ValueError): validate_contact_review(self.root,set())
        self.app.remove(alias)
        ET.SubElement(self.n,'intent-filter')
        with self.assertRaises(ValueError): validate_contact_review(self.root,set())
