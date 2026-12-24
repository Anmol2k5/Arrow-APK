# Read-only local icon guidance

Arrow's native Guide can compare a **user-reviewed image crop** containing one icon on a flat background. Phone Agent can offer **one local read of the selected, permissioned app window** on Android 14+ when semantic matching cannot find a control. App-window reads are separately approved; only one lookup may own a bitmap across icon inference and local OCR, and a stale or cancelled callback cannot publish a result. During cancellation, pixels are recycled as soon as the current local reader releases them, not while it is still using them. A device-wide screenshot is not used. The Android capture boundary still applies, and a protected, stale, cancelled or mismatched window yields no result. For a one-window read, icon matching is restricted to a set of at most 12 eligible unlabelled accessibility control bounds, with no sensitive, editable or labelled descendant. If a matching icon appears twice, Arrow does not suggest one. A local text match must not contradict a detected icon or choose between multiple matching icons. Potentially private OCR in either the full local transcript or bounded labels withholds the entire hint.

Recognized shapes: search, back, close, add, pause, play, three-line menu, three-dot overflow in either orientation, simple check mark and microphone. The extended classifier adds home, camera, shutter (aperture blades), switch camera, next/previous track, settings, attachment, gallery, share, send, delete, edit, save, download, refresh, tab, fullscreen and exit fullscreen. Plain circles cannot uniquely identify a shutter. The read-only crop tool supports the full vocabulary. App-window lookups are subject to the more restrictive Phone Agent label and screen policies, so a sensitive or blocked action may have no corresponding lookup.

The inference starts with a median opaque border, extracts high-contrast ink and preserves aspect ratio. A local nearest-neighbour classifier compares the normalized mask with procedural geometric prototypes and a small set of labelled 24×24 binary exemplars. The exemplars include counterexamples such as crossed-out controls. Packed bits allow fast intersection-over-union scoring. The app needs no download or network access for inference. Related shapes must clear an absolute overlap floor and a class margin. Connected-component checks reject, for example, a filled check-circle as two pause bars. The class must remain the same across three contrast cutoffs; a cutoff-sensitive glyph abstains. These are similarity scores, not probabilities or estimates of what a control does.

Outputs are names and, for a one-window read, a coarse location such as “upper left.” On a unique result, Arrow can also briefly outline the matched box in the approved window. The outline is not touchable and is removed when the window or screen revision changes. Mismatched dimensions, ambiguous or incomplete OCR results, and protected windows have no visual outline. The UI says to verify manually. There is no conversion from the visual path to an executable target, touch, coordinate injection, or model action grant. A microphone picture is not a recording instruction. No pixels are uploaded or persisted by this path. Android can hide capture or suppress access; custom content with no suitable accessibility control, protected surfaces, low contrast, occlusion, clutter, complex multi-symbol regions and unrecognized artwork may result in no hint.

## Reproducible evaluation

From the repository root:

```sh
bash phone-guide/tests/icon-perception/run.sh
ARROW_ICON_ANDROID_PLATFORM="$ANDROID_SDK_ROOT/platforms/android-35" \
  bash phone-guide/tests/icon-perception/run.sh
```

The shipped classifier includes resized and binarized Google Material icons from `@material-design-icons/svg@0.14.15`. The source license and attribution are in `phone-guide/res/raw/arrow_material_icons_license.txt`. To regenerate the Java data from the SHA-512-pinned package and exercise the optional sharp-style evaluation, run these commands from the repository root in a Python environment with Cairo support.

```sh
python3 -m pip install CairoSVG==2.8.2 Pillow==11.3.0
archive="$(npm pack --silent @material-design-icons/svg@0.14.15 --pack-destination /tmp)"
python3 phone-guide/tests/icon-perception/build_exemplars.py "/tmp/$archive"
ARROW_ICON_PACKAGE="/tmp/$archive" bash phone-guide/tests/icon-perception/run.sh
```

The first two offline commands need a JDK, Adwaita icon theme and an SVG rasterizer (`rsvg-convert` or Inkscape); the SDK run needs the official API 35 SDK platform resources. The fixtures rasterize vectors into light, dark and offset tinted crops. The compiled product excludes test assets. Native platform tests use Android API 35 revision 2 downloaded from Google as `platform-35_r02.zip` (SHA-256 `0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0`). Adwaita and SDK artwork retain their respective upstream authorship; none is committed here.

| Controlled local corpus | Correct / known variants | Incorrect labels | Unknowns correctly rejected | Host classifier-only p50 / p95 |
| --- | ---: | ---: | ---: | ---: |
| Adwaita controls | 86 / 114 | 0 | 60 / 60 | 0.093 / 0.461 ms |
| Android API 35 platform vectors | 60 / 72 | 0 | 30 / 30 | 0.205 / 0.420 ms |
| Material sharp | 143 / 174 | 0 | 72 / 72 | 0.154 / 0.478 ms |

The remaining known samples abstained. Repeated raster variants of one vector are not independent screens. The Material sharp evaluation includes all 19 new classes and play. It requires at least one positive match per class. Some sharp vectors share geometry with the reference styles. Android vectors also use Material designs. Development outcomes influenced tuning. The Adwaita variants of delete, refresh, save and send all abstained. These measurements exclude decode/render and Android capture latency. They do **not** measure arbitrarily styled apps, emulator screenshots, camera quality, general icon recognition, hardware latency, or population error. Check selected crops and real Phone Agent guidance on a physical phone before relying on them.
