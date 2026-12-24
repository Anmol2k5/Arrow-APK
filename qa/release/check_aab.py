"""Compare the test-signed base bundle with the verified APK from the same Gradle build."""
import hashlib
from pathlib import Path
import sys
from xml.etree import ElementTree as ET
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts/ci"))
from apk_secret_guard import verify_no_obvious_secrets


def sha(z, name):
    with z.open(name) as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def verify(aab, apk, manifest, expected_version):
    root = ET.parse(manifest).getroot()
    a = "{http://schemas.android.com/apk/res/android}"
    if root.get("package") != "com.arrowcompanion.apk" or root.get(a + "versionCode") != expected_version:
        raise ValueError("Wrong bundle package or version")
    app = root.find("application")
    if app is None or any(app.get(a + k, "false") != "false" for k in ("debuggable", "testOnly")):
        raise ValueError("Not a release variant")
    with zipfile.ZipFile(aab) as b, zipfile.ZipFile(apk) as p:
        if b.testzip() or "BundleConfig.pb" not in b.namelist() or "base/manifest/AndroidManifest.xml" not in b.namelist():
            raise ValueError("Corrupt/incomplete bundle")
        verify_no_obvious_secrets(b)
        # Compare actual runtime payloads, not just their filenames.
        libs = {s for s in p.namelist() if s.startswith("lib/") and s.endswith(".so")}
        blibs = {s[5:] for s in b.namelist() if s.startswith("base/lib/") and s.endswith(".so")}
        if not libs or libs != blibs or any(not s.startswith("lib/arm64-v8a/") for s in libs):
            raise ValueError("ARM64 library set differs from verified base APK")
        for s in sorted(libs | {"assets/index.android.bundle"}):
            if sha(b, "base/" + s) != sha(p, s):
                raise ValueError("Runtime bundle payload differs from verified base APK")
        return len(libs)


if __name__ == "__main__":
    print(f"Verified base application ID, version, release flags, Hermes payload and {verify(*sys.argv[1:])} identical ARM64 libraries")
