import base64
from importlib.util import module_from_spec, spec_from_file_location
from pathlib import Path
import struct
import unittest
import zlib

spec=spec_from_file_location('render_evidence',Path(__file__).with_name('save-render-evidence.py'))
mod=module_from_spec(spec)
spec.loader.exec_module(mod)


def chunk(kind,payload):
    return struct.pack('>I',len(payload))+kind+payload+struct.pack('>I',zlib.crc32(kind+payload))


def report(width=128,height=128):
    png=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',width,height,8,6,0,0,0))
    png+=chunk(b'IDAT',zlib.compress((b'\0'+b'\x80\0\0\xff'*width)*height))+chunk(b'IEND',b'')
    return "INSTRUMENTATION_RESULT: arrow_first_pixel_ms=101\nINSTRUMENTATION_RESULT: arrow_synthetic_png="+base64.b64encode(png).decode()


class EvidenceTests(unittest.TestCase):
    def test_decode_synthetic(self):
        self.assertEqual(mod.evidence(report())[1],101)
    def test_reject_other_dimensions(self):
        with self.assertRaises(ValueError):
            mod.evidence(report(64,128))
    def test_reject_duplicate_image(self):
        with self.assertRaises(ValueError):
            mod.evidence(report()+"\n"+report())
    def test_reject_bad_time(self):
        with self.assertRaises(ValueError):
            mod.evidence(report().replace("ms=101","ms=9999999"))

    def test_reject_damaged_image(self):
        prefix, raw = report().split('arrow_synthetic_png=',1)
        png = bytearray(base64.b64decode(raw))
        for bad in (png[:-3], png+b'x', png[:36]+bytearray([png[36]^64])+png[37:]):
            with self.assertRaises(ValueError):
                mod.evidence(prefix+'arrow_synthetic_png='+base64.b64encode(bad).decode())
