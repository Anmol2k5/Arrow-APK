import io
from unittest import TestCase, main
from zipfile import ZipFile
from check_aab import verify

MANIFEST = b'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.arrowcompanion.apk" android:versionCode="7"><application /></manifest>'
RUNTIME = {'assets/index.android.bundle': b'hermes fixture', 'lib/arm64-v8a/libtest.so': b'library fixture'}


class BundleGate(TestCase):
    def manifests(self, replacements=None, removed=None, xml=MANIFEST):
        def archive(data):
            out = io.BytesIO()
            with ZipFile(out, 'w') as z:
                for k, v in data.items(): z.writestr(k, v)
            out.seek(0)
            return out
        data = {**{'base/'+k:v for k,v in RUNTIME.items()}, 'BundleConfig.pb':b'cfg',
                'base/manifest/AndroidManifest.xml': b'pb', **(replacements or {})}
        if removed: del data[removed]
        return verify(archive(data), archive(RUNTIME), io.BytesIO(xml), '7')
    def test_matching_payload(self): self.assertEqual(self.manifests(), 1)
    def test_wrong_runtime(self):
        for s in RUNTIME:
            with self.subTest(s=s), self.assertRaises(ValueError):
                self.manifests({'base/'+s:b'other'})
    def test_wrong_abi(self):
        with self.assertRaises(ValueError):
            self.manifests({'base/lib/x86_64/libtest.so':b'other'})
    def test_wrong_version(self):
        with self.assertRaises(ValueError): self.manifests(xml=MANIFEST.replace(b'"7"',b'"6"'))
    def test_wrong_package(self):
        with self.assertRaises(ValueError): self.manifests(xml=MANIFEST.replace(b'com.arrowcompanion.apk',b'other'))
    def test_debuggable(self):
        with self.assertRaises(ValueError): self.manifests(xml=MANIFEST.replace(b'<application ',b'<application android:debuggable="true" '))
    def test_secrets(self):
        with self.assertRaises(ValueError): self.manifests({'base/assets/.env':b'fixture'})
    def test_wrong_module(self):
        with self.assertRaises(ValueError): self.manifests(removed='base/manifest/AndroidManifest.xml')

if __name__ == '__main__': main()
