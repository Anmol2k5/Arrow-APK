"""Validate the independent system contact picker / reviewed external draft boundary."""
A='{http://schemas.android.com/apk/res/android}'
ACTIVITY='dev.arrow.apk.BuddyContactActivity'
FORBIDDEN={f'android.permission.{p}' for p in ('READ_CONTACTS','WRITE_CONTACTS','READ_CALL_LOG',
    'WRITE_CALL_LOG','CALL_PHONE','CALL_PRIVILEGED','ANSWER_PHONE_CALLS','SEND_SMS','READ_SMS','RECEIVE_SMS')}


def validate_contact_review(root, permissions):
    nodes=[n for n in root.findall('./application/activity') if n.get(A+'name')==ACTIVITY]
    if len(nodes)!=1:
        raise ValueError('Missing or duplicate contact-review activity')
    n=nodes[0]
    if (n.get(A+'exported')!='false' or n.get(A+'excludeFromRecents')!='true'
            or n.get(A+'taskAffinity')!='' or n.findall('intent-filter')
            or any(a.get(A+'targetActivity')==ACTIVITY for a in root.findall('./application/activity-alias'))):
        raise ValueError('Contact review must remain explicit, private and out of Recents')
    if permissions & FORBIDDEN:
        raise ValueError('Contact picker and drafts must not acquire direct contacts, call or SMS authority')
