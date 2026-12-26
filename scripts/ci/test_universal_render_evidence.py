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
    def test_failed_run_preserves_only_valid_known_fixture_fields(self):
        packet=report()+'\nINSTRUMENTATION_RESULT: arrow_private_screenshot_png=UNTRUSTED'
        self.assertEqual(set(mod.failed_fixture_images(packet,'overlay')), {'synthetic'})
        self.assertEqual(mod.failed_fixture_images(packet.replace('arrow_synthetic_png','arrow_showcase_png'),'base'),{})
        with self.assertRaises(ValueError):mod.failed_fixture_images(report()+'\n'+report(),'overlay')
        with self.assertRaises(ValueError):mod.failed_fixture_images(report(width=64),'base')
        with self.assertRaises(ValueError):mod.failed_fixture_images(packet,'arbitrary-path')
        self.assertFalse(mod.failed_fixture_images('INSTRUMENTATION_CODE: 0','overlay'))

    def test_reject_bad_time(self):
        with self.assertRaises(ValueError):
            mod.evidence(report().replace("ms=101","ms=9999999"))

    def test_reject_damaged_image(self):
        prefix, raw = report().split('arrow_synthetic_png=',1)
        png = bytearray(base64.b64decode(raw))
        for bad in (png[:-3], png+b'x', png[:36]+bytearray([png[36]^64])+png[37:]):
            with self.assertRaises(ValueError):
                mod.evidence(prefix+'arrow_synthetic_png='+base64.b64encode(bad).decode())


def synthetic_capture(first, second, left=(242,21,19), right=(5,240,51), filt=0):
    """Interoperable small RGB images; fixtures exercise all 5 PNG row filters."""
    pixels=bytearray();prior=bytes(128*3)
    for y in range(128):
        row=b''.join(bytes(left if first[0]<=x<first[1] and 15<=y<55 else right if second[0]<=x<second[1] and 71<=y<91 else (3,5,11)) for x in range(128))
        pixels.append(filt)
        for x,v in enumerate(row):
            a=row[x-3] if x>=3 else 0;b=prior[x];c=prior[x-3] if x>=3 else 0
            if filt==4:
                p=a+b-c; d=tuple(abs(p-v) for v in (a,b,c));pre=(a,b,c)[d.index(min(d))]
            else:pre=(0,a,b,(a+b)//2)[filt]
            pixels.append((v-pre)&255)
        prior=row
    png=b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',128,128,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(pixels))+chunk(b'IEND',b'')
    return base64.b64encode(png).decode()


class ProductionFrameEvidenceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        base=synthetic_capture((5,20),(85,100));focus=synthetic_capture((50,95),(85,100),filt=4)
        edit=synthetic_capture((5,20),(85,100),left=(23,244,56),filt=1)
        cls.fields=dict(arrow_synthetic_png=base,arrow_focused_png=focus,arrow_recolored_png=edit,arrow_reopened_png=base,
                        arrow_straight_png=synthetic_capture((10,30),(0,0),left=(1,240,60)),
                        arrow_bent_png=synthetic_capture((17,45),(0,0),left=(1,240,60)),arrow_rig_pause='PASS',arrow_bookmark_pixels='PASS',
                        arrow_rotation_background='PASS',arrow_surface_resize='PASS',arrow_scene_stop='PASS',arrow_png_roundtrip='PASS',
                        arrow_exported_glb_reopen='PASS',arrow_first_pixel_ms=76,arrow_sampled_intervals=5,
                        arrow_fixture_meshes=2,arrow_fixture_triangles=24,arrow_fixture_glb_bytes=1400,
                        arrow_animation_max_sample_pss_kib=96100,arrow_cadence_window_ms=240,arrow_sampled_p50_ms=24,arrow_sampled_p95_ms=75,arrow_before_pss_kib=81123,
                        arrow_during_pss_kib=95870,arrow_after_release_pss_kib=89993)

    def test_all_png_filters(self):
        for f in range(5):
            _,red,green,_,_,_=mod.decode(synthetic_capture((5,20),(85,100),filt=f))
            self.assertEqual((len(red),green),(15*40,15*20))

    def run_report(self,updates=None,profile='base',gpu_mode='swangle'):
        data={**self.fields,**(updates or {})}
        return mod.measured_report('\n'.join('INSTRUMENTATION_RESULT: '+k+'='+str(v) for k,v in data.items()),profile,gpu_mode)

    def test_measured_manifest_and_digests(self):
        summary,images=self.run_report()
        self.assertEqual(len(images),6);self.assertEqual(summary['metrics']['sampled_interval_p95_ms'],75)
        self.assertNotIn('fps',summary['metrics'])
        self.assertEqual(summary['images']['material']['red_pixels'],0)
        self.assertEqual(len(summary['images']['focus']['sha256']),64)

    def test_backend_identity_and_no_deprecated_modes(self):
        for mode in ('swangle','swiftshader','software'):
            evidence,_=self.run_report(gpu_mode=mode)
            self.assertEqual(evidence['requested_emulator_gpu_mode'],mode)
        for mode in ('swiftshader_indirect','auto','host',''):
            with self.assertRaises(ValueError):self.run_report(gpu_mode=mode)

    def test_duplicate_frame_cannot_claim_camera_or_edit(self):
        for key in ('arrow_focused_png','arrow_recolored_png'):
            with self.assertRaises(ValueError):self.run_report({key:self.fields['arrow_synthetic_png']})
        with self.assertRaises(ValueError):self.run_report({'arrow_reopened_png':self.fields['arrow_recolored_png']})

    def test_skinned_frames_must_displace_visible_green_pixels(self):
        with self.assertRaises(ValueError):self.run_report({'arrow_bent_png':self.fields['arrow_straight_png']})
        with self.assertRaises(ValueError):self.run_report({'arrow_bent_png':self.fields['arrow_reopened_png']})

    def test_optional_measurement_and_overlay_frame(self):
        with self.assertRaises(ValueError):self.run_report({'arrow_sampled_intervals':0})
        with self.assertRaises(ValueError):self.run_report({'arrow_sampled_p50_ms':9999})
        with self.assertRaises(ValueError):self.run_report({'arrow_showcase_png':self.fields['arrow_synthetic_png']},'overlay')
        with self.assertRaises(ValueError):self.run_report({'arrow_scene_stop':'SKIPPED'})

    def test_sustained_actual_presentation_and_sampled_memory(self):
        summary,_=self.run_report()
        self.assertEqual(summary['metrics']['observed_texture_updates_per_second'],20.83)
        self.assertEqual(summary['metrics']['max_of_recorded_process_pss_kib'],96100)
        for key in ('arrow_fixture_meshes','arrow_fixture_glb_bytes','arrow_cadence_window_ms','arrow_fixture_triangles','arrow_animation_max_sample_pss_kib'):
            with self.subTest(key=key),self.assertRaises(ValueError):self.run_report({key:0})

    def test_crc_valid_but_invalid_inflation_rejected(self):
        hdr=chunk(b'IHDR',struct.pack('>IIBBBBB',128,128,8,2,0,0,0))
        for raw in (b'',b'\x00'*60_000):
            txt=base64.b64encode(b'\x89PNG\r\n\x1a\n'+hdr+chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b'')).decode()
            with self.assertRaises(ValueError):mod.decode(txt)
