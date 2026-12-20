# Read-only local icon guidance

Arrow's native Guide can compare a **user-reviewed image crop** containing one icon on a flat background. Phone Agent can offer **one local read of the selected, permissioned app window** on Android 14+ when semantic matching cannot find a control. App-window reads are separately approved; a device-wide screenshot is not used. The Android capture boundary still applies, and a protected, stale, cancelled or mismatched window yields no result. For a one-window read, icon matching is restricted to a set of at most 12 eligible unlabelled accessibility control bounds, with no sensitive, editable or labelled descendant. If a matching icon appears twice, Arrow does not suggest one. An actual local text match is kept separate and can take precedence.

Recognized shapes: search, back, close, add, pause, play, three-line menu, three-dot overflow in either orientation, simple check mark and microphone. The inference starts with a median opaque border, extracts high-contrast ink and preserves aspect ratio. It scores the normalized mask against original procedural geometric prototypes. Related shapes must clear an absolute overlap floor and a class margin. Connected-component checks reject, for example, a filled check-circle as two pause bars. The class must remain the same across three contrast cutoffs; a cutoff-sensitive glyph abstains. These are similarity scores, not probabilities or estimates of what a control does.

Outputs are names and, for a one-window read, a coarse location such as “upper left.” The UI says to verify manually. There is no conversion from the visual path to an executable target, touch, coordinate injection, or model action grant. A microphone picture is not a recording instruction. No pixels are uploaded or persisted by this path. Android can hide capture or suppress access; custom content with no suitable accessibility control, protected surfaces, low contrast, occlusion, clutter, complex multi-symbol regions and unrecognized artwork may result in no hint.

## Reproducible evaluation

From the repository root:

```sh
bash phone-guide/tests/icon-perception/run.sh
ARROW_ICON_ANDROID_PLATFORM="$ANDROID_SDK_ROOT/platforms/android-35" \
  bash phone-guide/tests/icon-perception/run.sh
```

Needs a JDK, Adwaita icon theme and an SVG rasterizer (`rsvg-convert` or Inkscape); the second run needs the official API 35 SDK platform resources. The fixtures rasterize independently authored vectors into hand-sized light, dark, and offset tinted crops; the procedural prototypes are generated inside the real classifier and contain no external artwork. The compiled product does not package these test assets. Native platform tests use Android API 35 revision 2 downloaded from Google as `platform-35_r02.zip` (SHA-256 `0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0`). Adwaita and SDK artwork retain their respective upstream authorship; none is committed here.

| Controlled local corpus | Correct / known variants | Incorrect labels | Unknowns correctly rejected | Host classifier-only p50 / p95 |
| --- | ---: | ---: | ---: | ---: |
| Adwaita controls | 58 / 60 | 0 | 72 / 72 | 0.181 / 0.856 ms |
| Android API 35 platform vectors | 42 / 48 | 0 | 42 / 42 | 0.226 / 1.118 ms |

The remaining known samples abstained. Repeated raster variants of one vector are not independent screens. The two source families differ from the procedural prototypes but their development outcomes influenced tuning. These measurements exclude decode/render and Android capture latency. They do **not** measure arbitrarily styled apps, emulator screenshots, camera quality, general icon recognition, hardware latency, or population error. Check selected crops and real Phone Agent guidance on a physical phone before relying on them.
