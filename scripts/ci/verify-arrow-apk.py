"""Fail closed on an unexpected ABI, package, component, permission or missing release payload."""
import hashlib
import re
import sys
import zipfile
from pathlib import Path
from xml.etree import ElementTree as ET

from apk_camera_profile import validate_camera_manifest
from apk_feature_profile import validate_nano_manifest
from apk_overlay_profile import validate_overlay_manifest
from apk_wake_profile import validate_wake_manifest
from apk_reminder_profile import validate_reminder_manifest
from apk_secret_guard import verify_no_obvious_secrets
from apk_contact_review import validate_contact_review
from apk_video_study import validate_video_study
from apk_fixture_isolation import verify_fixture_isolation
from apk_renderer_payload import verify_renderer_payload
from apk_native_loadability import validate_loads

apk, manifest, inspector, *flags = sys.argv[1:]
mode = flags[0] if flags else 'base'
abi = flags[1] if len(flags) == 2 else 'arm64-v8a'
if len(flags) > 2 or abi not in ('arm64-v8a', 'x86_64') or (abi == 'x86_64' and mode not in ('base', 'overlay')):
    sys.exit('Unexpected APK profile / ABI')
ns = '{http://schemas.android.com/apk/res/android}'
root = ET.parse(manifest).getroot()
assert root.get('package') == 'com.arrowcompanion.apk', 'Unexpected app identity'
uses = root.find('uses-sdk')
assert uses is not None and uses.get(ns + 'targetSdkVersion') == '36'
app = root.find('application')
assert app is not None and app.get(ns + 'debuggable', 'false') == 'false'
assert app.get(ns + 'testOnly', 'false') == 'false'
launchers = [node for node in app.findall('activity')
             if any(n.get(ns + 'name') == 'android.intent.category.LAUNCHER'
                    for n in node.findall('intent-filter/category'))]
assert len(launchers) == 1, 'Missing or ambiguous launch activity'
assert any(n.get(ns + 'name') == 'android.app.shortcuts' and n.get(ns + 'resource')
           for n in launchers[0].findall('meta-data')), 'Phone Guide launcher shortcut not registered'


def component(tag, name):
    matches = [node for node in app.findall(tag) if node.get(ns + 'name') == name]
    assert len(matches) == 1, f'Missing or duplicate {name}'
    return matches[0]


provider = component('provider', 'dev.arrow.phone.CropProvider')
assert provider.get(ns + 'authorities') == 'com.arrowcompanion.apk.crop'
assert provider.get(ns + 'exported') == 'false'
assert provider.get(ns + 'grantUriPermissions') == 'true'
guide = component('activity', 'dev.arrow.phone.MainActivity')
assert any(n.get(ns + 'name') == 'android.intent.action.SEND' for n in guide.findall('intent-filter/action'))
calculator_review = component('activity', 'dev.arrow.calccheck.CalculatorHandoffActivity')
assert calculator_review.get(ns + 'exported') == 'false'
realtime = component('activity', 'dev.arrow.apk.RealtimeVoiceActivity')
assert realtime.get(ns + 'exported') == 'false' and not realtime.findall('intent-filter')
reading_card = component('activity', 'dev.arrow.apk.clipboard.ArrowReadingCardActivity')
assert reading_card.get(ns + 'exported') == 'false' and not reading_card.findall('intent-filter')
assert reading_card.get(ns + 'taskAffinity') == 'com.arrowcompanion.apk.readingcard'
assert reading_card.get(ns + 'resizeableActivity') == 'true'
lab = component('activity', 'dev.arrow.apk.DeviceFixtureActivity')
assert lab.get(ns + 'exported') == 'false'
review = component('activity', 'dev.arrow.apk.CooperativeFixtureActivity')
assert review.get(ns + 'exported') == 'false', 'Fixture launch/review must stay private'
tile = component('service', 'dev.arrow.phone.GuideTile')
assert tile.get(ns + 'permission') == 'android.permission.BIND_QUICK_SETTINGS_TILE'
service = component('service', 'dev.arrow.apk.BluetoothSettingsObserver')
action = 'android.accessibilityservice.AccessibilityService'
accessibility = [node.get(ns + 'name') for node in app.findall('service')
                 if any(a.get(ns + 'name') == action for a in node.findall('intent-filter/action'))]
expected = ['dev.arrow.apk.BluetoothSettingsObserver']
if mode == 'overlay':
    expected.append('dev.arrow.apk.PhoneAgentService')
    agent = component('service', expected[-1])
    assert agent.get(ns+'permission') == 'android.permission.BIND_ACCESSIBILITY_SERVICE'
    assert any(m.get(ns+'name') == 'android.accessibilityservice' and m.get(ns+'resource') for m in agent.findall('meta-data'))
else:
    assert not any(m.get(ns+'name') == 'dev.arrow.apk.PhoneAgentService' for m in app.findall('service'))
assert sorted(accessibility) == sorted(expected)
# System PiP is separate from SYSTEM_ALERT_WINDOW. It must not become an exported
# arbitrary-scene entry point in any build profile.
scene_share = component('provider', 'dev.arrow.apk.drawing.UniversalSceneShareProvider')
assert scene_share.get(ns+'authorities') == 'com.arrowcompanion.apk.universal-scene-share'
assert scene_share.get(ns+'exported') == 'false' and scene_share.get(ns+'grantUriPermissions') == 'true'
assert any(m.get(ns+'name') == 'android.support.FILE_PROVIDER_PATHS' for m in scene_share.findall('meta-data'))
scene_pip = component('activity', 'dev.arrow.apk.drawing.UniversalPipActivity')
assert scene_pip.get(ns+'exported') == 'false' and not scene_pip.findall('intent-filter')
assert scene_pip.get(ns+'supportsPictureInPicture') == 'true'
assert scene_pip.get(ns+'excludeFromRecents') == 'true'
assert component('activity','dev.arrow.apk.AgentMediaActivity').get(ns+'exported') == 'false'
media = component('provider','dev.arrow.apk.AgentMediaProvider')
assert media.get(ns+'exported') == 'false' and media.get(ns+'grantUriPermissions') == 'true'
assert media.get(ns+'authorities') == 'com.arrowcompanion.apk.agentmedia'
assert service.get(ns + 'permission') == 'android.permission.BIND_ACCESSIBILITY_SERVICE'
assert any(n.get(ns + 'name') == 'android.accessibilityservice'
           and n.get(ns + 'resource') for n in service.findall('meta-data'))
xmltree = Path(inspector).read_text()
assert re.search(r'packageNames[^\n]*="com\.android\.settings"', xmltree)
for attr in ('canPerformGestures', 'canTakeScreenshot'):
    assert re.search(rf'{attr}[^\n]*=(?:\(type 0x12\)\s*)?(?:false|0x0+)(?:\s|$)', xmltree), attr
permissions = {n.get(ns + 'name') for n in root if n.tag.startswith('uses-permission')}
assert {'android.permission.INTERNET', 'android.permission.RECORD_AUDIO'} <= permissions
try:
    validate_camera_manifest(root, permissions)
    from apk_contact_review import confirm_empty_affinity, ACTIVITY
    import os, subprocess
    contact = root.find(f"./application/activity[@{ns}name='{ACTIVITY}']")
    if contact is not None and contact.get(ns+'taskAffinity') != '':
        tool = Path(os.environ['ANDROID_HOME']) / 'build-tools/37.0.0/aapt2'
        binary = subprocess.check_output([str(tool), 'dump', 'xmltree', '--file', 'AndroidManifest.xml', apk], text=True)
        confirm_empty_affinity(root, binary)
    validate_contact_review(root, permissions)
    validate_nano_manifest('base' if mode == 'overlay' else mode, permissions, uses.get(ns + 'minSdkVersion'))
    validate_overlay_manifest(mode, root, permissions)
    validate_wake_manifest(mode, root, permissions)
    validate_reminder_manifest(root, permissions)
except ValueError as error:
    sys.exit(f'Unexpected APK profile: {error}')
assert not permissions.intersection({
    'android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION',
    'android.permission.READ_EXTERNAL_STORAGE',
    'android.permission.WRITE_EXTERNAL_STORAGE',
    'android.permission.MANAGE_EXTERNAL_STORAGE',
    'android.permission.QUERY_ALL_PACKAGES',
    'android.permission.REQUEST_INSTALL_PACKAGES',
}), 'Unexpected privileged permission'
visible_packages = {node.get(ns + 'name') for node in root.findall('./queries/package')}
assert {'com.google.android.youtube', 'com.google.android.calculator', 'com.android.calculator2', 'com.arrowcompanion.fixture', 'dev.arrow.practice.calculator'} <= visible_packages
visible_document_providers = {
    node.get(ns + 'authorities') for node in root.findall('./queries/provider')
}
assert {'com.android.externalstorage.documents', 'com.android.providers.downloads.documents'} <= visible_document_providers, (
    'Missing reviewed local document provider visibility')
queries = {node.get(ns+'name') for node in root.findall('./queries/intent/action')}
assert {'android.speech.RecognitionService', 'android.intent.action.TTS_SERVICE',
        'android.settings.BLUETOOTH_SETTINGS', 'android.settings.DISPLAY_SETTINGS',
        'android.settings.BATTERY_SAVER_SETTINGS', 'android.settings.WIFI_SETTINGS',
        'android.intent.action.SHOW_TIMERS', 'android.media.action.STILL_IMAGE_CAMERA',
        'android.media.action.VIDEO_CAMERA', 'android.settings.SETTINGS',
        'android.settings.APPLICATION_DETAILS_SETTINGS'} <= queries, 'Missing reviewed destination visibility query'
assert any(intent.find(f"action[@{ns}name='android.intent.action.MAIN']") is not None
           and intent.find(f"category[@{ns}name='android.intent.category.LAUNCHER']") is not None
           for intent in root.findall('./queries/intent')), 'Missing launchable-app picker query'
assert 'com.android.alarm.permission.SET_ALARM' not in permissions, 'Unexpected authority to set timers or alarms'
assert {'android.intent.action.SET_TIMER', 'android.intent.action.SET_ALARM'}.isdisjoint(queries), 'Unexpected timer write destination query'

with zipfile.ZipFile(apk) as archive:
    verify_no_obvious_secrets(archive)
    names = archive.namelist()
    assert len(names) == len(set(names)), 'Duplicate ZIP member'
    assert archive.testzip() is None
    notice = 'assets/licenses/Freedive-MIT.txt'
    source = Path(__file__).resolve().parents[2] / 'mobile/modules/arrow-drawing-board/android/src/main' / notice
    assert archive.read(notice) == source.read_bytes(), 'Missing or modified Freedive MIT notice'
    filament_notice = 'assets/licenses/Filament-Apache-2.0.txt'
    assert archive.read(filament_notice) == (source.parent / 'Filament-Apache-2.0.txt').read_bytes(), 'Missing or modified Filament license notice'
    third_party = 'Filament-third-party.txt'
    assert archive.read('assets/licenses/' + third_party) == (source.parent / third_party).read_bytes(), 'Missing Filament component notices'
    axes_license = 'assets/licenses/Rotation-Axes-CC-BY-4.0.txt'
    assert archive.read(axes_license) == (source.parent / 'Rotation-Axes-CC-BY-4.0.txt').read_bytes(), 'Missing or modified rotation axes attribution'
    assert hashlib.sha256(archive.read('assets/catalog/rotation-axes.gltf')).hexdigest() == 'e03c667bb6c00f44d3172d5219adb3e406c4428fa5aaf275e8b45e6589795427', 'Missing or modified bundled rotation axes'
    skin_license = 'assets/licenses/SimpleSkin-CC0.txt'
    assert archive.read(skin_license) == (source.parent / 'SimpleSkin-CC0.txt').read_bytes(), 'Missing or modified joint animation attribution'
    assert hashlib.sha256(archive.read('assets/catalog/joint-animation.gltf')).hexdigest() == 'ab50835c678af3c6eb4335ba0a50d462300ee198fe307dbf886e74d6a2501ff9', 'Missing or modified bundled joint animation'
    with archive.open('assets/index.android.bundle') as bundle:
        assert bundle.read(8) == bytes.fromhex('c61fbc03c103191f'), 'Missing release Hermes bytecode'
    libraries = [n for n in names if re.fullmatch(r'lib/[^/]+/[^/]+\.so', n)]
    assert {n.split('/')[1] for n in libraries} == {abi}
    assert {'libreactnative.so', 'libhermesvm.so', 'libc++_shared.so', 'libfilament-jni.so', 'libgltfio-jni.so'} <= {Path(n).name for n in libraries}
    alignments = []
    for name in libraries:
        try:
            with archive.open(name) as lib:
                alignments.append(validate_loads(lib, archive.getinfo(name).file_size, abi))
        except ValueError as error:
            sys.exit(f"Unexpected ELF in {name}: {error}")
    print(f"Validated {len(libraries)} {abi} ELF shared objects; minimum PT_LOAD alignment {min(alignments)} bytes")
    verify_renderer_payload(archive, abi)
    dex = [archive.read(n) for n in names if re.fullmatch(r'classes\d*\.dex', n)]
    verify_fixture_isolation(dex, abi)
    validate_video_study(root, permissions, dex)
    for marker in (
        b'Ldev/arrow/apk/PhoneGuideModule;',
        b'Ldev/arrow/apk/OrganizerReminderModule;',
        b'Ldev/arrow/apk/OrganizerAlarmReceiver;',
        b'Ldev/arrow/apk/drawing/ArrowDrawingBoardModule;',
        b'ArrowUniversalShelf', b'ArrowUniversalAsset', b'ArrowUniversalPip',
        b'universalScene', b'universalState', b'onUniversalPick', b'onUniversalStatus',
        b'previewVoiceLaunch', b'confirmVoiceLaunch', b'cancelVoiceLaunch',
        b'Ldev/arrow/calccheck/ArrowCalculatorCheckModule;',
        b'Ldev/arrow/apk/LocalAssistantVoice;',
        b'Ldev/arrow/apk/BluetoothSettingsObserver;',
        b'Ldev/arrow/apk/DeviceFixtureActivity;',
        b'Ldev/arrow/apk/ArrowFrontCameraActivity;',
        b'Ldev/arrow/apk/clipboard/ArrowChatClipboardModule;',
        b'Ldev/arrow/localmodel/ArrowLocalModelModule;',
        b'openApprovedSetting',
        b'readBatterySaverState',
        b'previewApprovedApp',
        b'confirmApprovedApp',
    ):
        assert any(marker in item for item in dex), marker
    if mode == 'overlay':
        assert any(b'startArrowIsland' in item for item in dex), 'Missing Arrow Island bridge'
        assert any(b'Ldev/arrow/apk/ArrowShortcutOverlayService;' in item for item in dex), 'Missing overlay service bytecode'
        for wake in (b'Ldev/arrow/apk/WakeService;', b'Ldev/arrow/apk/WakeSetupActivity;',
                     b'openAssistantWakeSettings', b'consumeWakeDetection'):
            assert any(wake in item for item in dex), wake
    models = [n for n in names if n.startswith('assets/mlkit-google-ocr-models/')]
    for script in ('/Latn_ctc/', '/Deva_ctc/'):
        assert any(script in n and n.endswith('lstm_model.fb') for n in models), script
print(f'Verified release Hermes bundle, {abi} ELF libraries, Bluetooth inspector scope, OCR models, native modules and manifest (profile: {mode}).')
