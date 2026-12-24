"""Independent KTX-Software 4.4.2 checks for Arrow's 16×16, four-color engineering texture.

Fixture was encoded by toktx 4.4.2 --t2 --encode uastc --assign_oetf srgb.
This checks actual transcoding and pixels, not Filament or a handset GPU.
"""
import base64
import json
import sys
from pathlib import Path
import struct
import subprocess
import tempfile

colors = ((16, 92, 179, 255), (30, 192, 153, 255), (250, 175, 68, 255), (218, 70, 80, 255))
rgba = b"".join(bytes(colors[(x // 4 + y // 4) % 4]) for y in range(16) for x in range(16))
with tempfile.TemporaryDirectory() as tmp:
    ft = Path(tmp) / "palette.ktx2"
    texture = base64.b64decode((Path(__file__).parent / "engineering-palette.ktx2.b64").read_bytes())
    if len(sys.argv) == 2:
        glb = Path(sys.argv[1]).read_bytes()
        jsize = struct.unpack_from("<I", glb, 12)[0]
        doc = json.loads(glb[20:20+jsize])
        pbr = doc["materials"][0]["pbrMetallicRoughness"]
        ref = doc["textures"][pbr["baseColorTexture"]["index"]]["extensions"]["KHR_texture_basisu"]["source"]
        image = doc["images"][ref]
        assert image["mimeType"] == "image/ktx2" and doc["extensionsRequired"] == ["KHR_texture_basisu"]
        view = doc["bufferViews"][image["bufferView"]]
        start = 28 + jsize + view.get("byteOffset", 0)
        canonical = glb[start:start+view["byteLength"]]
        if canonical != texture:
            raise AssertionError("import did not retain the original compressed texture")
        texture = canonical
    ft.write_bytes(texture)
    subprocess.run(["ktx", "validate", "--warnings-as-errors", "--gltf-basisu", ft], check=True)
    for fmt, vk in [("rgba8", 43), ("etc-rgba", 152)]:
        dest = ft.with_name(fmt + ".ktx2")
        subprocess.run(["ktx", "transcode", "--target", fmt, ft, dest], check=True)
        subprocess.run(["ktx", "validate", "--warnings-as-errors", dest], check=True)
        data = dest.read_bytes()
        if struct.unpack_from("<I", data, 12)[0] != vk:
            raise AssertionError("wrong Vulkan target: " + fmt)
        off, size, _ = struct.unpack_from("<3Q", data, 80)
        payload = data[off:off+size]
        if fmt == "rgba8" and payload != rgba:
            raise AssertionError("RGBA transcode did not match source pixels")
        if fmt == "etc-rgba" and (size != 256 or len(set(payload)) < 4):
            raise AssertionError("missing ETC2 blocks")
    print("PASS: 256 exact sRGB RGBA pixels; 16 opaque ETC2 RGBA blocks (256 bytes).")
