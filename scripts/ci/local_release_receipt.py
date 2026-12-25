"""Bind the local signed release receipt to a frozen Git tree and Gradle's actual bundle.

This is a build-time identity/repackaging check, never evidence of installation or runtime.
Public metadata only: source revision/tree and profile. Nothing from the host environment.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import struct
import subprocess
import zipfile

MARKER = "arrow-source-v1.json"
HBC = b"\xc6\x1f\xbc\x03\xc1\x03\x19\x1f"
MAX_BUNDLE = 128 * 1024 * 1024
HEX = re.compile(r"[0-9a-f]{40}\Z")


def git(repo, *args):
    return subprocess.check_output(["git", "-C", str(repo), *args])


def marker(commit, tree):
    if not HEX.fullmatch(commit) or not HEX.fullmatch(tree):
        raise ValueError("full Git object IDs required")
    return (json.dumps({"schema": 1, "profile": "overlay", "commit": commit, "tree": tree},
                       sort_keys=True, separators=(",", ":")) + "\n").encode()


def archive_receipt(repo, sha, source):
    """Require stock regular-file blob bytes *and* executable-bit parity in the build root."""
    if not HEX.fullmatch(sha) or git(repo, "rev-parse", "--verify", sha + "^{commit}").decode().strip() != sha:
        raise ValueError("expected exact immutable commit")
    tree = git(repo, "rev-parse", sha + "^{tree}").decode().strip()
    rows = git(repo, "ls-tree", "-rz", "--full-tree", tree).split(b"\x00")
    files = 0
    root = source.resolve(strict=True)
    for row in filter(None, rows):
        entry, name = row.split(b"\t", 1)
        mode, kind, oid = entry.split()
        if kind != b"blob" or mode not in (b"100644", b"100755"):
            raise ValueError("unsupported source entry (symlink or submodule)")
        path = root / os.fsdecode(name)
        if not path.resolve(strict=True).is_relative_to(root) or path.resolve(strict=True) != path:
            raise ValueError("archive entry follows a link: " + os.fsdecode(name))
        attrs = path.stat()
        if not stat.S_ISREG(attrs.st_mode) or bool(attrs.st_mode & 0o111) != (mode == b"100755"):
            raise ValueError("archive mode mismatch: " + os.fsdecode(name))
        digest = hashlib.sha1(f"blob {attrs.st_size}\0".encode(), usedforsecurity=False)
        with path.open("rb") as stream:
            for chunk in iter(lambda: stream.read(131072), b""):
                digest.update(chunk)
        if digest.hexdigest() != oid.decode():
            raise ValueError("archive blob mismatch: " + os.fsdecode(name))
        files += 1
    if not files:
        raise ValueError("empty archive")
    return tree, files


def digest(file):
    h = hashlib.sha256()
    for chunk in iter(lambda: file.read(131072), b""):
        h.update(chunk)
    return h.hexdigest()


def attest(apk, bundle, commit, tree):
    with zipfile.ZipFile(apk) as z:
        keys = z.namelist()
        if len(keys) != len(set(keys)):
            raise ValueError("duplicate ZIP member")
        id_name = "assets/" + MARKER
        expected = marker(commit, tree)
        if z.getinfo(id_name).file_size != len(expected) or z.read(id_name) != expected:
            raise ValueError("signed APK identifies a different source tree or commit")
        packaged = z.getinfo("assets/index.android.bundle")
        if not 128 < packaged.file_size <= MAX_BUNDLE or bundle.stat().st_size != packaged.file_size:
            raise ValueError("release bundle byte length mismatch")
        with z.open(packaged) as f:
            header = f.read(36)
        if len(header) != 36 or header[:8] != HBC or not struct.unpack_from("<I",header,8)[0] or struct.unpack_from("<I",header,32)[0] != packaged.file_size:
            raise ValueError("invalid Hermes bytecode header or declared file length")
        with bundle.open("rb") as original, z.open(packaged) as actual:
            sha = digest(actual)
            if sha != digest(original):
                raise ValueError("packaged bundle does not match the Gradle release output")
        with apk.open("rb") as original:
            apk_sha = digest(original)
        return dict(commit=commit, tree=tree, apkSha256=apk_sha, apkBytes=apk.stat().st_size,
                    hermesVersion=struct.unpack_from("<I",header,8)[0],
                    hermesBytes=packaged.file_size, hermesSha256=sha,
                    profile="overlay", scope="package-only (not installation or device execution)")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    modes = p.add_subparsers(dest="cmd", required=True)
    stage = modes.add_parser("stamp")
    stage.add_argument("repo", type=Path)
    stage.add_argument("commit")
    stage.add_argument("source", type=Path)
    check = modes.add_parser("verify")
    check.add_argument("commit")
    check.add_argument("tree")
    check.add_argument("apk", type=Path)
    check.add_argument("gradle_bundle", type=Path)
    args = p.parse_args()
    if args.cmd == "stamp":
        tree, count = archive_receipt(args.repo, args.commit, args.source)
        path = args.source / "mobile/android/app/src/main/assets" / MARKER
        path.parent.mkdir(parents=True, exist_ok=True)
        if path.resolve() != path.absolute() or path.exists():
            raise ValueError("refusing to overwrite an existing source marker")
        with path.open("xb") as f:
            f.write(marker(args.commit, tree))
        print(json.dumps({"commit": args.commit, "tree": tree, "matchedTrackedFiles": count}))
    else:
        print(json.dumps(attest(args.apk, args.gradle_bundle, args.commit, args.tree),sort_keys=True))


if __name__ == "__main__":
    main()
