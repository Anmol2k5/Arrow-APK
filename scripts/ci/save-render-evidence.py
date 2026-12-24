"""Read only the synthetic 128x128 PNG and time-to-pixels from our disposable AVD probe."""
import base64
import struct
import sys
import zlib
from pathlib import Path


def evidence(report):
    values = {}
    for line in report.splitlines():
        for name in ("arrow_synthetic_png", "arrow_first_pixel_ms"):
            prefix = f"INSTRUMENTATION_RESULT: {name}="
            if line.startswith(prefix):
                if name in values:
                    raise ValueError("duplicate instrument evidence")
                values[name] = line[len(prefix):]
    raw = values["arrow_synthetic_png"]
    if len(raw) > 132_000:
        raise ValueError("oversized PNG evidence")
    png = base64.b64decode(raw, validate=True)
    if len(png) < 64 or png[:8] != b"\x89PNG\r\n\x1a\n" or png[12:16] != b'IHDR' or struct.unpack(">II", png[16:24]) != (128, 128):
        raise ValueError("unexpected synthetic render PNG")
    # A marker or a truncated header is not a saved image. Require the complete
    # PNG envelope and chunk CRCs without decoding arbitrary untrusted data.
    cursor, have_data, ended = 8, False, False
    while cursor + 12 <= len(png):
        length, = struct.unpack_from(">I", png, cursor)
        kind = png[cursor+4:cursor+8]
        end = cursor + 12 + length
        if end > len(png):
            raise ValueError("truncated PNG chunk")
        crc, = struct.unpack_from(">I", png, end-4)
        if zlib.crc32(png[cursor+4:end-4]) != crc:
            raise ValueError("damaged PNG chunk")
        if kind == b'IHDR' and (cursor != 8 or length != 13):
            raise ValueError("unexpected PNG header")
        if kind == b'IDAT' and length:
            have_data = True
        if kind == b'IEND':
            if length or not have_data or end != len(png):
                raise ValueError("unexpected PNG ending")
            ended = True
        cursor = end
    if not ended:
        raise ValueError("incomplete PNG")
    ms = values["arrow_first_pixel_ms"]
    if not ms.isascii() or not ms.isdigit() or not 0 <= int(ms) <= 60_000:
        raise ValueError("unexpected timing measurement")
    return png, int(ms)


if __name__ == "__main__":
    text = Path(sys.argv[1]).read_text()
    png, elapsed = evidence(text)
    out = Path(sys.argv[2])
    (out/"universal-fixture-render.png").write_bytes(png)
    if sys.argv[3] == "overlay":
        scene, _ = evidence(text.replace("arrow_synthetic_png=", "unused=").replace("arrow_showcase_png=", "arrow_synthetic_png="))
        (out/"universal-passenger-aeroplane.png").write_bytes(scene)
    (out/"universal-first-pixels.txt").write_text(
        f"Emulator only: {elapsed} ms from constructing fixture view to observed red+green pixels; not device FPS.\n")
