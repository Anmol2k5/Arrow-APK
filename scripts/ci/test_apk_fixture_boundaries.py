"""Validate the separate test APKs' component/permission boundary; never weaken the app manifest."""
import sys
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"


def validate(root, kind):
    fixture = kind == "fixture"
    packages = {"fixture":"com.arrowcompanion.fixture","instrumentation":"dev.arrow.ci.instrumentation","calculator":"dev.arrow.practice.calculator"}
    package = packages[kind]
    if root.get("package") != package:
        raise ValueError("wrong test package")
    if any(node.tag.startswith("uses-permission") or node.tag in ("permission", "shared-user-id")
           for node in root) or root.get(A + "sharedUserId"):
        raise ValueError("test APK must not request authority")
    app = root.find("application")
    if app is None or app.get(A + "allowBackup") != "false" or app.get(A + "debuggable", "false") != "false":
        raise ValueError("unsafe test application flags")
    components = [n for n in app if n.tag in ("activity", "activity-alias", "provider", "receiver", "service")]
    if kind == "calculator":
        if len(components) != 1 or components[0].tag != "activity" or components[0].get(A+"name") not in (".CalculatorActivity", package+".CalculatorActivity") or components[0].get(A+"exported") != "true":
            raise ValueError("only the standalone calculator launcher may be exported")
        if root.find("instrumentation") is not None or [n.get(A+"name") for n in root.findall("./queries/package")] != ["com.arrowcompanion.apk"] or any(n.tag != 'package' for n in root.findall("./queries/*")):
            raise ValueError("standalone calculator cannot instrument or enumerate other applications")
        intents = components[0].findall("intent-filter")
        if len(intents) != 1 or [n.get(A+"name") for n in intents[0].findall("action")] != ["android.intent.action.MAIN"] or [n.get(A+"name") for n in intents[0].findall("category")] != ["android.intent.category.LAUNCHER"] or intents[0].find("data") is not None:
            raise ValueError("calculator exposes only ordinary launcher entry")
    elif fixture:
        if len(components) != 1 or components[0].tag != "activity":
            raise ValueError("fixture exports only its controlled session activity")
        activity = components[0]
        if activity.get(A + "name") not in (".SessionActivity", package + ".SessionActivity") or activity.get(A + "exported") != "true" or activity.find("intent-filter") is not None:
            raise ValueError("unexpected fixture entry point")
        if root.find("instrumentation") is not None:
            raise ValueError("fixture must not instrument Arrow")
        if [n.get(A+"name") for n in root.findall("./queries/package")] != ["com.arrowcompanion.apk"] or any(n.tag != 'package' for n in root.findall("./queries/*")):
            raise ValueError("fixture package visibility must be limited to Arrow")
    else:
        if components or app.get(A + "testOnly") != "true":
            raise ValueError("instrumentation must not declare regular components")
        runners = root.findall("instrumentation")
        if len(runners) != 1 or runners[0].get(A+"targetPackage") != "com.arrowcompanion.apk" or runners[0].get(A+"name") != "dev.arrow.ci.ArrowRunner":
            raise ValueError("wrong instrumentation target")


class FixtureBoundaryTests(unittest.TestCase):
    def test_instrumentation_occupies_own_package_and_targets_only_arrow(self):
        doc = ET.parse(Path(__file__).resolve().parents[2] / "qa/instrumentation/AndroidManifest.xml").getroot()
        validate(doc, "instrumentation")
        doc.find("instrumentation").set(A+"targetPackage", "com.android.settings")
        with self.assertRaises(ValueError): validate(doc, "instrumentation")

    def test_unexpected_authority_rejected(self):
        doc = ET.parse(Path(__file__).resolve().parents[2] / "qa/instrumentation/AndroidManifest.xml").getroot()
        ET.SubElement(doc, "uses-permission", {A+"name":"android.permission.INTERNET"})
        with self.assertRaises(ValueError): validate(doc, "instrumentation")

    def test_fixture_cannot_export_a_service(self):
        doc = ET.fromstring(f'<manifest xmlns:android="{A[1:-1]}" package="com.arrowcompanion.fixture"><queries><package android:name="com.arrowcompanion.apk"/></queries><application android:allowBackup="false"><activity android:name=".SessionActivity" android:exported="true"/></application></manifest>')
        validate(doc, "fixture")
        ET.SubElement(doc.find("application"), "service", {A+"name":".Bridge", A+"exported":"true"})
        with self.assertRaises(ValueError): validate(doc, "fixture")


if __name__ == "__main__":
    if len(sys.argv) == 4:
        validate(ET.parse(sys.argv[1]).getroot(), "fixture")
        validate(ET.parse(sys.argv[2]).getroot(), "instrumentation")
        validate(ET.parse(sys.argv[3]).getroot(), "calculator")
    else:
        unittest.main()
