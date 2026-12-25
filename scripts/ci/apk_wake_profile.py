"""Require the user-started wake word microphone service only in the Overlay APK."""
from xml.etree import ElementTree as ET

NS = '{http://schemas.android.com/apk/res/android}'
MIC_FGS = 'android.permission.FOREGROUND_SERVICE_MICROPHONE'
WAKE_SERVICE = 'dev.arrow.apk.WakeService'
WAKE_SETUP = 'dev.arrow.apk.WakeSetupActivity'


def validate_wake_manifest(profile: str, root: ET.Element, permissions: set[str]) -> None:
    def named(tag: str, name: str) -> list[ET.Element]:
        return [n for n in root.findall('./application/' + tag) if n.get(NS + 'name') == name]

    services = named('service', WAKE_SERVICE)
    setup = named('activity', WAKE_SETUP)
    if profile != 'overlay':
        if services or setup or MIC_FGS in permissions:
            raise ValueError('Wake word must be isolated from Standard and Nano')
        return
    required = {MIC_FGS, 'android.permission.FOREGROUND_SERVICE',
                'android.permission.RECORD_AUDIO', 'android.permission.POST_NOTIFICATIONS'}
    if not required <= permissions or len(services) != 1 or len(setup) != 1:
        raise ValueError('Overlay wake word manifest or permissions are incomplete')
    service, = services
    entry, = setup
    if any(n.get(NS + 'exported') != 'false' or n.findall('intent-filter') for n in (service, entry)):
        raise ValueError('Wake word components must be private and filter-free')
    if (service.get(NS + 'stopWithTask') != 'false'
            or service.get(NS + 'foregroundServiceType') not in ('microphone', '128', '0x80', '0x00000080')):
        raise ValueError('Wake word service must be microphone-only and handle task removal explicitly')
    for receiver in root.findall('./application/receiver'):
        actions = [a.get(NS + 'name') for a in receiver.findall('intent-filter/action')]
        if 'android.intent.action.BOOT_COMPLETED' in actions and not (
            receiver.get(NS + 'name') == 'dev.arrow.apk.OrganizerAlarmReceiver'
            and receiver.get(NS + 'exported') == 'false'
            and actions == ['android.intent.action.BOOT_COMPLETED']
        ):
            raise ValueError('Wake word may only start from user interaction, not boot')
