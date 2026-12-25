from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import unittest
import warnings
import zipfile

from local_release_receipt import HBC, MARKER, archive_receipt, attest, marker


class SourceAndPackageBinding(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.a, self.b = "a"*40, "b"*40
        self.bundle = self.root/"bundle"
        data = bytearray(256)
        data[:8] = HBC
        struct.pack_into("<I", data, 8, 99)
        struct.pack_into("<I", data, 32, len(data))
        self.bundle.write_bytes(data)
        self.apk = self.root/"fixture.apk"

    def package(self, metadata=None, payload=None):
        with zipfile.ZipFile(self.apk, "w") as z:
            z.writestr("assets/"+MARKER, marker(self.a, self.b) if metadata is None else metadata)
            z.writestr("assets/index.android.bundle", self.bundle.read_bytes() if payload is None else payload)

    def check(self):
        return attest(self.apk, self.bundle, self.a, self.b)

    def test_bytes_and_public_identity_match(self):
        self.package()
        record = self.check()
        self.assertEqual(record["tree"], self.b)
        self.assertEqual((record["hermesBytes"],record["hermesVersion"]),(256,99))
        self.assertEqual(record["profile"],"overlay")

    def test_same_size_different_bundle_rejected(self):
        blob = bytearray(self.bundle.read_bytes()); blob[-1] ^= 1; self.package(payload=blob)
        with self.assertRaisesRegex(ValueError,"Gradle"): self.check()

    def test_wrong_commit_or_swapped_tree_rejected(self):
        for metadata in (marker(self.a,self.a), marker(self.b,self.b), marker(self.b,self.a)):
            self.package(metadata=metadata)
            with self.assertRaisesRegex(ValueError,"different source"): self.check()

    def test_bad_header_and_false_declared_length_rejected(self):
        for index in (0,8,32):
            blob = bytearray(self.bundle.read_bytes())
            if index == 32: blob[33] = 2
            else: blob[index] = 0
            self.package(payload=blob)
            with self.assertRaisesRegex(ValueError,"header"): self.check()

    def test_missing_or_ambiguous_marker_rejected(self):
        self.package()
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(self.apk,"a") as z: z.writestr("assets/"+MARKER, marker(self.a,self.b))
        with self.assertRaisesRegex(ValueError,"duplicate"): self.check()

    def test_archived_source_bytes_modes_and_links_bound(self):
        repo, export = self.root/"repo", self.root/"export"
        repo.mkdir(); export.mkdir()
        def git(*args): return subprocess.check_output(["git","-C",str(repo),*args],stderr=subprocess.DEVNULL)
        git("init","-q"); (repo/"run").write_text("example\n"); (repo/"run").chmod(0o755)
        git("add","run")
        git("-c","user.name=QA","-c","user.email=qa@example.invalid","commit","-qm","synthetic fixture")
        sha=git("rev-parse","HEAD").decode().strip()
        shutil.copy2(repo/"run",export/"run")
        self.assertEqual(archive_receipt(repo,sha,export),(git("rev-parse","HEAD^{tree}").decode().strip(),1))
        (export/"run").chmod(0o644)
        with self.assertRaisesRegex(ValueError,"mode"): archive_receipt(repo,sha,export)
        (export/"run").chmod(0o755); (export/"run").write_text("changed\n")
        with self.assertRaisesRegex(ValueError,"blob"): archive_receipt(repo,sha,export)
        (export/"run").unlink(); (export/"run").symlink_to(repo/"run")
        with self.assertRaisesRegex(ValueError,"link"): archive_receipt(repo,sha,export)
        with self.assertRaisesRegex(ValueError,"immutable"): archive_receipt(repo,"HEAD",export)
