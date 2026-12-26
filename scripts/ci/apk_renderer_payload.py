"""Identify the executable load segments of the two reviewed 3D JNI artifacts.

A release packager may rewrite section/debug tables when stripping an AAR. Hash
actual executable PT_LOAD bytes (excluding the mutable ELF file header) instead.
Separately require 16 KiB alignment of every loadable segment, not just zipalign.
This is build provenance, not a runtime rendering test.
"""
import hashlib
import struct

# Derived from the official Maven Central Filament 1.75.0 AARs documented in
# docs/universal-renderer.md. Update deliberately after reviewing replacement AARs.
EXPECTED = {
    ("arm64-v8a", "libfilament-jni.so"): "33733adeb5e2314c94435daf0b2177d208812a09265dbfca31f8039a4fd61b9f",
    ("arm64-v8a", "libgltfio-jni.so"): "46e88f131f554c70fe5673ece2b4e5f007f4b6c8a0170eabba9b27539a82accb",
    ("x86_64", "libfilament-jni.so"): "48d28ab00c0b27a0f3ccfa55fb210dbd8d487a5102c5ed5d640ca697cff6ebc0",
    ("x86_64", "libgltfio-jni.so"): "f911bb220077f5541cd30e945622d822251b7e525cf7d0bed7f3788babe938d6",
}


def executable_fingerprint(data, abi):
    machines = {"arm64-v8a": 183, "x86_64": 62}
    if abi not in machines or len(data) < 64 or data[:7] != b"\x7fELF\x02\x01\x01":
        raise ValueError("invalid 64-bit little-endian renderer library")
    etype, machine = struct.unpack_from("<HH", data, 16)
    offset, = struct.unpack_from("<Q", data, 32)
    ph_size, count = struct.unpack_from("<HH", data, 54)
    if etype != 3 or machine != machines[abi] or ph_size != 56 or not 1 <= count <= 128 or offset < 64 or offset+ph_size*count > len(data):
        raise ValueError("unexpected renderer ELF machine or program headers")
    sha = hashlib.sha256()
    executable = 0
    for i in range(count):
        kind, flags, start, address, _, size, memory, alignment = struct.unpack_from("<IIQQQQQQ", data, offset+i*ph_size)
        if kind != 1:  # PT_LOAD
            continue
        if size > memory or start + size > len(data) or alignment < 16384 or alignment & (alignment-1) or start % alignment != address % alignment:
            raise ValueError("invalid or non-16-KiB aligned renderer segment")
        if not flags & 1:  # PF_X
            continue
        if flags & 2 or size == 0:
            raise ValueError("invalid writable or empty executable segment")
        # e_shoff and related section table fields can differ after strip, but
        # the actual executable image, program headers and mapped bounds cannot.
        begin = max(64, start)
        if begin >= start+size:
            raise ValueError("renderer code segment too short")
        sha.update(struct.pack("<IQQQQ", flags, address, size, memory, alignment))
        sha.update(memoryview(data)[begin:start+size])
        executable += 1
    if not executable:
        raise ValueError("renderer library contains no executable segments")
    return sha.hexdigest()


def verify_renderer_payload(archive, abi):
    for lib in ("libfilament-jni.so", "libgltfio-jni.so"):
        path = "lib/" + abi + "/" + lib
        if archive.getinfo(path).file_size > 24 * 1024 * 1024:
            raise ValueError("unexpected renderer binary size: " + lib)
        actual = executable_fingerprint(archive.read(path), abi)
        if actual != EXPECTED[(abi, lib)]:
            raise ValueError("renderer executable differs from pinned Filament 1.75.0: " + lib)
