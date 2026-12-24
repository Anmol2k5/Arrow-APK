"""Verify minified DEX membership of non-exported, emulator-only test drivers."""
DRIVERS = (b'Ldev/arrow/apk/CatalogCheck;', b'Ldev/arrow/apk/DeviceLauncherCheck;',
           b'Ldev/arrow/apk/drawing/UniversalRenderCheck;', b'Ldev/arrow/apk/drawing/UniversalRenderProbeScene;',
           b'Ldev/arrow/apk/UniversalVoiceCheck;', b'Ldev/arrow/apk/drawing/UniversalShareCheck;')


def verify_fixture_isolation(dex, abi):
    if abi not in ('arm64-v8a', 'x86_64'):
        raise ValueError('Unknown ABI for fixture isolation')
    for marker in DRIVERS:
        # Fixture driver names are kept for the Java test entry, never kept in the ARM product.
        if any(marker in part for part in dex) != (abi == 'x86_64'):
            raise ValueError('Unexpected emulator-only driver inventory: ' + marker.decode())
