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


def confirm_empty_affinity(root, dump):
    """Some SDK XML printers omit empty strings. Require explicit compiled evidence."""
    import re
    nodes = [n for n in root.findall('./application/activity') if n.get(A+'name') == ACTIVITY]
    if len(nodes) != 1:
        raise ValueError('Missing or duplicate contact-review activity')
    groups = []
    current = None
    for line in dump.splitlines():
        if line.lstrip().startswith('E: '):
            current = {} if line.lstrip().startswith('E: activity ') else None
            if current is not None:
                groups.append(current)
        elif current is not None:
            attr = re.fullmatch(r'\s*A: http://schemas.android.com/apk/res/android:(name|taskAffinity)\(0x[0-9a-fA-F]+\)="([^"]*)"(?: \(Raw: ".*"\))?\s*', line)
            if attr:
                current[attr[1]] = attr[2]
    matches = [g for g in groups if g.get('name') == ACTIVITY]
    if len(matches) != 1 or matches[0].get('taskAffinity') != '':
        raise ValueError('Contact review needs explicit compiled empty affinity')
    nodes[0].set(A+'taskAffinity', '')
