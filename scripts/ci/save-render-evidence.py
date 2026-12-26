"""Validate and archive only the 128x128 app-owned test renders from an ephemeral AVD."""
import base64
import hashlib
import json
import re
import struct
import sys
import zlib
from pathlib import Path

MAX_PNG = 96 * 1024


def value(report, key):
    prefix = 'INSTRUMENTATION_RESULT: ' + key + '='
    items = [s[len(prefix):] for s in report.splitlines() if s.startswith(prefix)]
    if len(items) != 1:
        raise ValueError('missing or repeated instrument field: ' + key)
    return items[0]


def measure(report, key, low, high):
    s = value(report, key)
    if re.fullmatch(r'[0-9]{1,9}', s) is None or not low <= int(s) <= high:
        raise ValueError('out of range instrument field: ' + key)
    return int(s)


def decode(raw):
    if len(raw) > (MAX_PNG+2)//3*4:
        raise ValueError('oversized PNG evidence')
    png = base64.b64decode(raw, validate=True)
    if len(png) < 64 or png[:8] != b'\x89PNG\r\n\x1a\n':
        raise ValueError('unexpected synthetic render PNG')
    i, channels, payload, ended = 8, None, bytearray(), False
    while i+12 <= len(png):
        length, = struct.unpack_from('>I', png, i)
        kind, end = png[i+4:i+8], i+12+length
        if end > len(png) or zlib.crc32(png[i+4:end-4]) != struct.unpack_from('>I', png, end-4)[0]:
            raise ValueError('damaged PNG chunk')
        data = png[i+8:end-4]
        if i == 8:
            if kind != b'IHDR' or length != 13:
                raise ValueError('missing IHDR')
            width,height,depth,color,compression,filter_type,interlace = struct.unpack('>IIBBBBB',data)
            if (width,height,depth,compression,filter_type,interlace)!=(128,128,8,0,0,0) or color not in (2,6):
                raise ValueError('unexpected render PNG format')
            channels = 3 if color==2 else 4
        elif kind == b'IHDR':
            raise ValueError('duplicate IHDR')
        elif kind == b'IDAT':
            payload.extend(data)
        elif kind == b'IEND':
            if data or not payload or end != len(png):
                raise ValueError('unexpected PNG ending')
            ended=True
        i=end
    if not channels or not ended:
        raise ValueError('incomplete PNG')
    stride=128*channels
    n=(stride+1)*128
    inflater=zlib.decompressobj()
    pixels=inflater.decompress(payload,n+1)
    if len(pixels)!=n or not inflater.eof or inflater.unconsumed_tail or inflater.unused_data:
        raise ValueError('invalid inflated PNG image')
    # Reverse standard PNG row filters, bounded to exactly 128x128 pixels.
    prev=bytearray(stride); red=set();green=0; colors=set();rgb=[]
    for y in range(128):
        index=y*(stride+1);f=pixels[index];row=bytearray(pixels[index+1:index+stride+1])
        if f>4: raise ValueError('invalid PNG filter')
        for x in range(stride):
            left=row[x-channels] if x>=channels else 0; up=prev[x]; corner=prev[x-channels] if x>=channels else 0
            if f==0: pred=0
            elif f==1: pred=left
            elif f==2: pred=up
            elif f==3: pred=(left+up)//2
            else:
                p=left+up-corner; a,b,c=abs(p-left),abs(p-up),abs(p-corner)
                pred=left if a<=b and a<=c else up if b<=c else corner
            row[x]=(row[x]+pred)&255
        for x in range(128):
            r,g,b=row[x*channels:x*channels+3]
            if r>g+22 and r>b+18:red.add(y*128+x)
            if g>r+20 and g>b+12:green+=1
            colors.add((r>>3,g>>3,b>>3));rgb.append((r,g,b))
        prev=row
    bg=rgb[0]
    different=sum(sum(abs(v-w) for v,w in zip(pixel,bg))>48 for pixel in rgb)
    return png,red,green,len(colors),different,rgb


def evidence(report):
    """Existing callers use this to check one bounded PNG and its observed latency."""
    return decode(value(report,'arrow_synthetic_png'))[0],measure(report,'arrow_first_pixel_ms',0,60_000)


def measured_report(report,profile,gpu_mode):
    if profile not in ('base','overlay'):raise ValueError('unsupported profile')
    if gpu_mode not in ('swangle','swiftshader','software'):raise ValueError('unsupported emulator graphics backend')
    captures={'fixture':'synthetic','focus':'focused','material':'recolored','exported-glb-reopen':'reopened','rig-straight':'straight','rig-bent':'bent'}
    if profile=='overlay':captures.update({'passenger-aeroplane':'showcase','aircraft-painted-blue':'aircraftblue','aircraft-undo':'aircraftundo'})
    results={name:decode(value(report,'arrow_'+key+'_png')) for name,key in captures.items()}
    first,focus,edit,reopened=(results[k] for k in ('fixture','focus','material','exported-glb-reopen'))
    if min(len(first[1]),first[2],len(reopened[1]),reopened[2])<18:
        raise ValueError('two-color scene did not present')
    if len(focus[1])<18 or len(focus[1]^first[1])<=max(20,len(first[1])//5):
        raise ValueError('camera movement not demonstrated')
    if len(edit[1])>=len(first[1])//4 or edit[2]<=first[2]:
        raise ValueError('material change not demonstrated')
    r0,r1=results['rig-straight'],results['rig-bent']
    def greens(frame):
        return {i for i,(r,g,b) in enumerate(frame[5]) if g>r+20 and g>b+12}
    if min(r0[2],r1[2])<48 or max(len(r0[1]),len(r1[1]))>=3 or len(greens(r0)^greens(r1))<=max(24,r0[2]//16):
        raise ValueError('skinned joint motion not demonstrated')
    if profile=='overlay':
        original,blue,restored=(results[k] for k in ('passenger-aeroplane','aircraft-painted-blue','aircraft-undo'))
        if original[3]<=8 or original[4]<=80:raise ValueError('aircraft frame blank or low diversity')
        def changed(a,b):
            return sum(sum(abs(v-w) for v,w in zip(p,q))>64 for p,q in zip(a[5],b[5]))
        def visibly_blue(frame):
            return sum(b>r+18 and b>g+8 for r,g,b in frame[5])
        delta=changed(original,blue)
        if delta<=80 or visibly_blue(blue)<=visibly_blue(original)+30:raise ValueError('no visible blue material edit')
        if changed(original,restored)>=delta//2 or changed(blue,restored)<=delta//2:raise ValueError('material undo not demonstrated')
    for k in ('arrow_rotation_background','arrow_scene_stop','arrow_png_roundtrip','arrow_exported_glb_reopen','arrow_rig_pause','arrow_bookmark_pixels','arrow_surface_resize'):
        if value(report,k)!='PASS':raise ValueError('incomplete fixture: '+k)
    ms=measure(report,'arrow_first_pixel_ms',0,60_000)
    intervals=measure(report,'arrow_sampled_intervals',2,1600)
    window=measure(report,'arrow_cadence_window_ms',1,60_000)
    metrics={'time_to_fixture_pixels_ms':ms,'sampled_presentation_intervals':intervals,
             'sampled_presentation_window_ms':window,
             'observed_texture_updates_per_second':round(intervals*1000/window,2),
             'fixture_glb_bytes':measure(report,'arrow_fixture_glb_bytes',32,5_000_000),
             'fixture_meshes':measure(report,'arrow_fixture_meshes',1,256),
             'fixture_triangles':measure(report,'arrow_fixture_triangles',1,500_000),
             'animation_max_sampled_process_pss_kib':measure(report,'arrow_animation_max_sample_pss_kib',1,16_000_000)}
    if intervals:
        a=measure(report,'arrow_sampled_p50_ms',0,60_000);b=measure(report,'arrow_sampled_p95_ms',0,60_000)
        if a>b:raise ValueError('unordered percentiles')
        metrics.update(sampled_interval_p50_ms=a,sampled_interval_p95_ms=b)
    for stage in ('before','during','after_release'):
        metrics[stage+'_process_pss_kib']=measure(report,'arrow_'+stage+'_pss_kib',1,16_000_000)
    metrics['max_of_recorded_process_pss_kib']=max(v for k,v in metrics.items() if k.endswith('process_pss_kib'))
    return ({'environment':'disposable x86_64 AVD, software graphics backend; not physical-device FPS or memory allocations',
             'requested_emulator_gpu_mode':gpu_mode,'profile':profile,'metrics':metrics,
             'images':{name:{'sha256':hashlib.sha256(v[0]).hexdigest(),'red_pixels':len(v[1]),'green_pixels':v[2],
                                   'quantized_colors':v[3],'width':128,'height':128} for name,v in results.items()}},
            {name:v[0] for name,v in results.items()})


def failed_fixture_images(report, profile):
    """Recover only explicitly named app-owned diagnostic textures. Never a passing verdict."""
    if profile not in ('base', 'overlay'): raise ValueError('unsupported profile')
    keys = ['synthetic','focused','recolored','reopened','straight','bent']
    if profile=='overlay': keys.extend(['showcase','aircraftblue','aircraftundo'])
    images={}
    for key in keys:
        field='arrow_'+key+'_png'
        if any(line.startswith('INSTRUMENTATION_RESULT: '+field+'=') for line in report.splitlines()):
            # value rejects repeated ambiguous fields, decode verifies PNG size, full
            # bounded inflation, CRC and row filters. No filesystem paths from UI data.
            images[key]=decode(value(report,field))[0]
    return images


if __name__ == '__main__' and len(sys.argv)==5 and sys.argv[1]=='--failed-diagnostics':
    src=Path(sys.argv[2]); report=src.read_text() if src.stat().st_size<=2*1024*1024 else ''
    images=failed_fixture_images(report,sys.argv[4])
    if images:
        out=Path(sys.argv[3])/'FAILED-synthetic-textures';out.mkdir(exist_ok=False)
        for name,data in images.items(): (out/(name+'.png')).write_bytes(data)
        (out/'diagnostic.json').write_text(json.dumps({'result':'FAILED — partial diagnostic images only, not verified outcomes',
           'source':'Synthetic 128x128 app-owned TextureView probe on x86_64 AVD',
           'profile':sys.argv[4],'images':{name:hashlib.sha256(data).hexdigest() for name,data in images.items()}},indent=2)+'\n')
    sys.exit(0)

if __name__ == '__main__':
    report=Path(sys.argv[1]).read_text();out=Path(sys.argv[2]);summary,images=measured_report(report,sys.argv[3],sys.argv[4])
    for name,data in images.items():
        fname='universal-fixture-render.png' if name=='fixture' else 'universal-'+name+'.png'
        (out/fname).write_bytes(data)
    (out/'universal-render-evidence.json').write_text(json.dumps(summary,indent=2)+'\n')
    (out/'universal-first-pixels.txt').write_text(
        f"Emulator only: {summary['metrics']['time_to_fixture_pixels_ms']} ms from constructing fixture view to observed red+green pixels; not device FPS.\n")
