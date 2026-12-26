import io
import struct
import unittest
from apk_native_loadability import validate_loads


def library(**opts):
    image = bytearray(512)
    image[:7] = b"\x7fELF\x02\x01\x01"
    struct.pack_into("<HHI",image,16,opts.get("type",3),opts.get("arch",183),1)
    struct.pack_into("<Q",image,32,opts.get("start",64))
    struct.pack_into("<HHH",image,52,64,56,opts.get("count",1))
    struct.pack_into("<IIQQQQQQ",image,64,opts.get("kind",1),opts.get("flags",5),
                     opts.get("off",0),opts.get("addr",0),0,opts.get("size",512),
                     opts.get("memory",512),opts.get("align",16384))
    return bytes(image)


class NativeLoadability(unittest.TestCase):
    def parse(self, abi="arm64-v8a", **kwargs):
        image = library(**kwargs)
        return validate_loads(io.BytesIO(image),len(image),abi)

    def test_arm64_and_test_emulator_architectures_separate(self):
        self.assertEqual(self.parse(),16384)
        self.assertEqual(self.parse("x86_64",arch=62,align=4096),4096)
        with self.assertRaises(ValueError): self.parse("x86_64",arch=183)

    def test_invalid_pt_load_despite_matching_elf_machine_and_zip_alignment(self):
        for options in (dict(align=4096),dict(align=24576),dict(addr=1),dict(off=12),
                        dict(size=513),dict(memory=100),dict(flags=7),dict(flags=4),dict(size=0),
                        dict(count=0),dict(count=253),dict(start=1),dict(type=2),dict(kind=2)):
            with self.subTest(options):
                with self.assertRaises(ValueError): self.parse(**options)
