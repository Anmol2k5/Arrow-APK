"""Render only direct-path Android SDK vectors as SVG for the *test* renderer; artwork is not shipped."""
import pathlib, sys, xml.etree.ElementTree as ET
platform, out = map(pathlib.Path, sys.argv[1:])
a = "{http://schemas.android.com/apk/res/android}"
assets = {
    "BACK": ["ic_ab_back_material"], "CLOSE": ["ic_clear_material"],
    "ADD": ["ic_plus"], "SEARCH": ["ic_search_api_material"],
    "MENU": ["ic_menu"], "MORE": ["ic_menu_moreoverflow_material"],
    "CHECK": ["ic_check_24dp"], "MICROPHONE": ["ic_voice_search_api_material"],
    "SHARE": ["ic_menu_share_material"], "SETTINGS": ["ic_settings_24dp"],
    "CAMERA": ["ic_camera"], "REFRESH": ["ic_menu_refresh"],
    "UNKNOWN": ["ic_print", "ic_folder_24dp",
                "ic_visibility", "ic_check_circle_24px", "ic_audio_media"]
}
for label, names in assets.items():
    for name in names:
        source = ET.parse(platform / "data" / "res" / "drawable" / (name + ".xml")).getroot()
        assert source.tag == "vector" and len(source) and all(p.tag=="path" for p in source), name
        svg = ET.Element("svg", {"xmlns": "http://www.w3.org/2000/svg",
            "viewBox":"0 0 "+source.attrib[a+"viewportWidth"]+" "+source.attrib[a+"viewportHeight"],
            "width":"64", "height":"64"})
        for p in source:
            # SDK vectors here use the control foreground tint. Render in black,
            # retaining path geometry, winding and alpha, then test both contrasts.
            ET.SubElement(svg, "path", {"d":p.attrib[a+"pathData"], "fill":"black",
                "fill-rule": "evenodd" if p.get(a+"fillType")=="evenOdd" else "nonzero",
                "fill-opacity":p.get(a+"fillAlpha","1")})
        ET.ElementTree(svg).write(out / (label+"-"+name+".svg"), encoding="utf-8")
