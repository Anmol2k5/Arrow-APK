"""Check every packaged ELF load mapping, without loading a third-party binary.

ZIP member alignment alone does not check ELF program headers, and the ELF
machine field alone does not establish that a loader can map its segments.
This is static package validation, not proof of install/GPU/runtime support.
"""
import struct


def validate_loads(stream, length, abi):
    machine, min_page = {"arm64-v8a": (183, 16384), "x86_64": (62, 4096)}[abi]
    header = stream.read(64)
    if len(header) != 64 or header[:7] != b"\x7fELF\x02\x01\x01":
        raise ValueError("expected ELF64 little endian")
    etype, arch, version = struct.unpack_from("<HHI",header,16)
    start = struct.unpack_from("<Q",header,32)[0]
    hsize, entsize, count = struct.unpack_from("<HHH",header,52)
    if ((etype,arch,version,hsize,entsize) != (3,machine,1,64,56)
            or not 1 <= count <= 256 or not 64 <= start <= 65536
            or start + entsize*count > length):
        raise ValueError("invalid shared object or program table")
    stream.read(start-64)
    executable = False
    loads = []
    for _ in range(count):
        data = stream.read(entsize)
        if len(data) != entsize:
            raise ValueError("truncated program header")
        kind, flags, off, addr, _, size, memory, align = struct.unpack("<IIQQQQQQ",data)
        if kind != 1:
            continue
        if (align < min_page or align & (align - 1) or addr % align != off % align
                or size > memory or off + size > length):
            raise ValueError("invalid load mapping or unsupported page alignment")
        if flags & 1:
            if not size or flags & 2:
                raise ValueError("empty or writable executable load")
            executable = True
        loads.append(align)
    if not executable:
        raise ValueError("missing executable load")
    return min(loads)
