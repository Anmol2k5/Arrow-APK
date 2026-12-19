#!/usr/bin/env python3
"""Resolve the inspector XML from the final APK, including shortened paths/names."""

import re
import subprocess
import sys
import zipfile
from dataclasses import dataclass, field


PACKAGE = "com.arrowcompanion.apk"
SERVICE = "dev.arrow.apk.BluetoothSettingsObserver"
META = "android.accessibilityservice"
ATTR = re.compile(
    r'^\s*A: http://schemas\.android\.com/apk/res/android:'
    r'(name|resource)\(0x[a-fA-F0-9]+\)=(?:"([^"]*)"|(@0x[a-fA-F0-9]+))(?:\s|$)'
)
ELEMENT = re.compile(r'^(\s*)E: ([\w-]+)(?:\s|$)')
RESOURCE = re.compile(r'^\s*resource (0x[a-fA-F0-9]+) (\S+)(?:\s|$)')
FILE = re.compile(r'^\s*\(([^)]*)\) \(file\) (res/[a-zA-Z0-9_./-]+\.xml) type=XML\s*$')


@dataclass
class Node:
    tag: str
    attributes: dict[str, str] = field(default_factory=dict)
    children: list["Node"] = field(default_factory=list)


def resource_id(manifest: str) -> int:
    root = Node("")
    stack: list[tuple[int, Node]] = [(-1, root)]
    for line in manifest.splitlines():
        if match := ELEMENT.match(line):
            indent = len(match.group(1))
            while stack[-1][0] >= indent:
                stack.pop()
            node = Node(match.group(2))
            stack[-1][1].children.append(node)
            stack.append((indent, node))
        elif match := ATTR.match(line):
            node = stack[-1][1]
            if match.group(1) in node.attributes:
                raise ValueError(f"duplicate {match.group(1)} in manifest node {node.tag}")
            # A quoted string spelling "@0x..." is not a compiled reference.
            key = match.group(1)
            node.attributes[key] = (match.group(2) if key == "name" else match.group(3)) or ""

    services = [
        service for document in root.children if document.tag == "manifest"
        for app in document.children if app.tag == "application"
        for service in app.children
        if service.tag == "service" and service.attributes.get("name") == SERVICE
    ]
    if len(services) != 1:
        raise ValueError(f"expected one compiled manifest service {SERVICE}; found {len(services)}")
    refs = [
        item.attributes.get("resource", "") for item in services[0].children
        if item.tag == "meta-data" and item.attributes.get("name") == META
    ]
    if len(refs) != 1 or not re.fullmatch(r'@0x[0-9a-fA-F]{8}', refs[0]):
        raise ValueError(f"expected one compiled {META} android:resource reference")
    return int(refs[0][1:], 16)


def resource_path(table: str, wanted: int, files: list[str]) -> str:
    package = None
    current = False
    count = 0
    values = []
    for line in table.splitlines():
        if line.startswith("Package name="):
            package = line.split()[1].removeprefix("name=")
            current = False
        elif match := RESOURCE.match(line):
            current = package == PACKAGE and int(match.group(1), 16) == wanted
            if current:
                count += 1
                if not match.group(2).startswith("xml/"):
                    raise ValueError("inspector reference is not an XML resource")
        elif current and not line.strip().startswith("type ") and line.strip():
            match = FILE.match(line)
            if not match:
                raise ValueError("expected file-backed inspector XML for every configuration")
            values.append(match.groups())
        elif line.strip().startswith("type "):
            current = False
    if count != 1 or not values or sum(config == "" for config, _ in values) != 1:
        raise ValueError(f"expected exactly one default inspector XML resource for ID 0x{wanted:08x}")
    paths = {path for _, path in values}
    if len(paths) != 1:
        raise ValueError("inspector has configuration-dependent XML contents; verify every variant")
    path = paths.pop()
    if any(part in ("", ".", "..") for part in path.split("/")) or files.count(path) != 1:
        raise ValueError(f"inspector XML path not safe and unique in APK: {path}")
    return path


def main(aapt2: str, apk: str) -> str:
    def dump(kind: str, *flags: str) -> str:
        return subprocess.run(
            [aapt2, "dump", kind, *flags, apk], check=True, capture_output=True, text=True
        ).stdout

    identifier = resource_id(dump("xmltree", "--file", "AndroidManifest.xml"))
    with zipfile.ZipFile(apk) as archive:
        return resource_path(dump("resources"), identifier, archive.namelist())


if __name__ == "__main__":
    try:
        print(main(*sys.argv[1:]))
    except subprocess.CalledProcessError as error:
        sys.exit(f"Couldn't resolve inspector XML: {(error.stderr or '').strip() or error}")
    except (OSError, ValueError, TypeError, zipfile.BadZipFile) as error:
        sys.exit(f"Couldn't resolve inspector XML: {error}")
