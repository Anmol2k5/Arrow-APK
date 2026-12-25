"""Only a private notification/alarm receiver may restore explicitly reviewed alarms on boot."""
from xml.etree import ElementTree as ET
NS='{http://schemas.android.com/apk/res/android}'
RECEIVER='dev.arrow.apk.OrganizerAlarmReceiver'
BOOT='android.intent.action.BOOT_COMPLETED'

def validate_reminder_manifest(root:ET.Element,permissions:set[str])->None:
    required={'android.permission.POST_NOTIFICATIONS','android.permission.RECEIVE_BOOT_COMPLETED'}
    forbidden={'android.permission.SCHEDULE_EXACT_ALARM','android.permission.USE_EXACT_ALARM','com.android.alarm.permission.SET_ALARM'}
    if not required<=permissions or forbidden & permissions:
        raise ValueError('Unexpected local reminder permissions')
    all_receivers=root.findall('./application/receiver')
    matches=[x for x in all_receivers if x.get(NS+'name')==RECEIVER]
    if len(matches)!=1 or matches[0].get(NS+'exported')!='false' or matches[0].get(NS+'directBootAware','false')!='false':
        raise ValueError('Reminder receiver must be unique, private, and unlocked-only')
    filters=matches[0].findall('intent-filter')
    if len(filters)!=1 or [x.tag for x in filters[0]]!=['action'] or filters[0][0].get(NS+'name')!=BOOT:
        raise ValueError('Unexpected reminder receiver intent filters')
    if any(BOOT==a.get(NS+'name') for r in all_receivers if r not in matches for a in r.findall('intent-filter/action')):
        raise ValueError('Unexpected extra boot receiver')
