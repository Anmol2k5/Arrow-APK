import struct
import unittest
from apk_renderer_payload import executable_fingerprint


def image(*, machine=183, alignment=16384, flags=5, size=128):
    data = bytearray(128)
    data[:7] = b"\x7fELF\x02\x01\x01"
    struct.pack_into("<HH", data, 16, 3, machine)
    struct.pack_into("<Q", data, 32, 64)
    struct.pack_into("<HH", data, 54, 56, 1)
    struct.pack_into("<IIQQQQQQ", data, 64, 1, flags, 0, 0, 0, size, size, alignment)
    data[120:] = b"CODE1234"
    return data


class RendererPayloadTest(unittest.TestCase):
    def test_code_change_detected_but_strip_metadata_ignored(self):
        data = image()
        original = executable_fingerprint(data, "arm64-v8a")
        struct.pack_into("<Q", data, 40, 4096)  # e_shoff is not mapped program content
        self.assertEqual(executable_fingerprint(data, "arm64-v8a"), original)
        data[-1] ^= 1
        self.assertNotEqual(executable_fingerprint(data, "arm64-v8a"), original)

    def test_cannot_substitute_4k_or_writable_code_or_another_architecture(self):
        for data in [image(alignment=4096), image(flags=7), image(machine=62), image(size=4096), image(flags=4)]:
            with self.subTest():
                with self.assertRaises(ValueError): executable_fingerprint(data, "arm64-v8a")

    def test_rejects_truncated_or_out_of_range_program_tables(self):
        data = image()
        with self.assertRaises(ValueError): executable_fingerprint(data[:40], "arm64-v8a")
        struct.pack_into("<Q", data, 32, 8192)
        with self.assertRaises(ValueError): executable_fingerprint(data, "arm64-v8a")
