import unittest
from xml.etree import ElementTree as ET
from apk_reminder_profile import validate_reminder_manifest,NS,RECEIVER,BOOT
class ReminderProfile(unittest.TestCase):
    permissions={'android.permission.POST_NOTIFICATIONS','android.permission.RECEIVE_BOOT_COMPLETED'}
    def fixture(self):
        root=ET.Element('manifest');app=ET.SubElement(root,'application');r=ET.SubElement(app,'receiver',{NS+'name':RECEIVER,NS+'exported':'false'});f=ET.SubElement(r,'intent-filter');ET.SubElement(f,'action',{NS+'name':BOOT});return root,app,r,f
    def test_private_receiver_only(self):
        root,app,r,f=self.fixture();validate_reminder_manifest(root,self.permissions)
        r.set(NS+'exported','true');self.assertRaises(ValueError,validate_reminder_manifest,root,self.permissions)
    def test_no_exact_alarms_or_extra_boot_receiver(self):
        root,app,r,f=self.fixture()
        for p in ('android.permission.SCHEDULE_EXACT_ALARM','android.permission.USE_EXACT_ALARM'):
            self.assertRaises(ValueError,validate_reminder_manifest,root,self.permissions|{p})
        other=ET.SubElement(app,'receiver');f2=ET.SubElement(other,'intent-filter');ET.SubElement(f2,'action',{NS+'name':BOOT})
        self.assertRaises(ValueError,validate_reminder_manifest,root,self.permissions)
    def test_no_direct_boot_or_missing_permission(self):
        root,app,r,f=self.fixture();self.assertRaises(ValueError,validate_reminder_manifest,root,set());r.set(NS+'directBootAware','true');self.assertRaises(ValueError,validate_reminder_manifest,root,self.permissions)
