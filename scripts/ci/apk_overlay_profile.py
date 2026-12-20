"""Enforce optional overlay permission and service boundaries on the final APK."""
from xml.etree import ElementTree as ET

_ANDROID = '{http://schemas.android.com/apk/res/android}'
OVERLAY = 'android.permission.SYSTEM_ALERT_WINDOW'
FOREGROUND = 'android.permission.FOREGROUND_SERVICE'
SPECIAL_USE = 'android.permission.FOREGROUND_SERVICE_SPECIAL_USE'
SERVICE = 'dev.arrow.apk.ArrowShortcutOverlayService'
PROPERTY = 'android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE'
JUSTIFICATION = 'Arrow user-started local shortcut'


# Manifest decoders may return symbolic flags or their binary integer representation.
_SPECIAL_FLAG = 0x40000000


def _service_type(raw: str) -> tuple[bool, bool]:
    names = [name.strip() for name in raw.split('|')]
    if 'specialUse' in names:
        return True, names == ['specialUse']
    try:
        bits = int(raw, 16 if raw.startswith(('0x', '0X')) else 10)
    except ValueError:
        return False, False
    return bits >= 0 and bool(bits & _SPECIAL_FLAG), bits == _SPECIAL_FLAG


def validate_overlay_manifest(profile: str, root: ET.Element, permissions: set[str]) -> None:
    def android(name: str) -> str:
        return _ANDROID + name

    services = root.findall('./application/service')
    matches = [s for s in services if s.get(android('name')) == SERVICE]
    special = [s for s in services if _service_type(s.get(android('foregroundServiceType'), ''))[0]]
    if profile not in {'base', 'nano', 'overlay'}:
        raise ValueError('Unknown overlay profile')
    if profile != 'overlay':
        if OVERLAY in permissions or SPECIAL_USE in permissions or matches or special:
            raise ValueError('Standard and Nano must not include the optional overlay service or permission')
        return
    if not {OVERLAY, FOREGROUND, SPECIAL_USE} <= permissions or len(matches) != 1 or special != matches:
        raise ValueError('Overlay build must declare exactly one expected special-use service plus its permissions')
    service, = matches
    if (service.get(android('exported')) != 'false'
        or service.get(android('stopWithTask')) != 'true'
        or not _service_type(service.get(android('foregroundServiceType'), ''))[1]
        or service.findall('intent-filter')):
        raise ValueError('Overlay service must be private, non-discoverable, stop with task, and be special-use only')
    properties = service.findall('property')
    if (len(properties) != 1 or properties[0].get(android('name')) != PROPERTY
        or properties[0].get(android('value')) != JUSTIFICATION):
        raise ValueError('Missing reviewed overlay foreground-use rationale')
