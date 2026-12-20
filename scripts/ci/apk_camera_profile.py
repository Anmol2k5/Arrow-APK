"""Keep native front-camera access confined to the visible reviewed activity."""

from xml.etree import ElementTree as ET

NS = '{http://schemas.android.com/apk/res/android}'
CAMERA = 'android.permission.CAMERA'
CAMERA_SERVICE = 'android.permission.FOREGROUND_SERVICE_CAMERA'
FRONT = 'dev.arrow.apk.ArrowFrontCameraActivity'
OPTIONAL = {
    'android.hardware.camera', 'android.hardware.camera.any',
    'android.hardware.camera.autofocus', 'android.hardware.camera.front',
}


def _declares_camera_service_type(value: str) -> bool:
    if 'camera' in value.split('|'):
        return True
    try:
        return bool(int(value, 16 if value.lower().startswith('0x') else 10) & 0x40)
    except ValueError:
        return False


def validate_camera_manifest(root: ET.Element, permissions: set[str]) -> None:
    if CAMERA not in permissions or CAMERA_SERVICE in permissions:
        raise ValueError('Expected visible camera runtime permission only')
    app = root.find('application')
    if app is None:
        raise ValueError('Missing application')
    entries = [a for a in app.findall('activity') if a.get(NS + 'name') == FRONT]
    if len(entries) != 1 or entries[0].get(NS + 'exported') != 'false' or entries[0].find('intent-filter') is not None:
        raise ValueError('Reviewed front camera must be private and non-discoverable')
    if any(alias.get(NS + 'targetActivity') == FRONT for alias in app.findall('activity-alias')):
        raise ValueError('Reviewed front camera must not be aliased')
    if any(_declares_camera_service_type(s.get(NS + 'foregroundServiceType', '')) for s in app.findall('service')):
        raise ValueError('Camera must not be hosted in a service')
    features = [n for n in root.findall('uses-feature') if n.get(NS + 'name') in OPTIONAL]
    if 'android.hardware.camera.front' not in {n.get(NS + 'name') for n in features} or any(
            n.get(NS + 'required') != 'false' for n in features):
        raise ValueError('All declared camera hardware must remain optional')
