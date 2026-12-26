"""The reviewed single-file lesson flow must not acquire library-wide Android permissions."""
A = '{http://schemas.android.com/apk/res/android}'
ACTIVITY = 'dev.arrow.phone.VideoStudyActivity'
FORBIDDEN = {f'android.permission.{name}' for name in (
    'READ_MEDIA_IMAGES','READ_MEDIA_VIDEO','READ_MEDIA_AUDIO','READ_MEDIA_VISUAL_USER_SELECTED',
    'ACCESS_MEDIA_LOCATION','READ_EXTERNAL_STORAGE','MANAGE_EXTERNAL_STORAGE','FOREGROUND_SERVICE_MEDIA_PROJECTION')}
MARKERS = (b'Ldev/arrow/phone/VideoStudyActivity;', b'Ldev/arrow/phone/LocalVideoDecoder;',
           b'reviewLocalVideoFrame', b'getScaledFrameAtTime')


def validate_video_study(root, permissions, dex):
    nodes = [n for n in root.findall('./application/activity') if n.get(A+'name') == ACTIVITY]
    if len(nodes) != 1 or nodes[0].get(A+'exported') != 'false' or nodes[0].findall('intent-filter'):
        raise ValueError('Local video study must be one explicit private activity')
    if any(n.get(A+'targetActivity') == ACTIVITY for n in root.findall('./application/activity-alias')):
        raise ValueError('Unexpected video study activity alias')
    if permissions & FORBIDDEN:
        raise ValueError('Unexpected broad media access for single-file study')
    for marker in MARKERS:
        if not any(marker + b'\x00' in part for part in dex):
            raise ValueError('Missing video study native/bridge/decoder marker: '+marker.decode('ascii'))
