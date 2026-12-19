# Manual screenshot guidance on Android

In **This Phone → Phone Guide → Guided tasks**, choose **Bluetooth headphones** or **Battery Saver**. This route works independently of the optional Settings Inspector and PC pairing. It is available in both the combined app and the standalone Phone Guide. It does not open, read, or operate another app by itself.

1. Follow the instruction in Android Settings yourself.
2. Return to the same Phone Guide activity, tap **Pick screenshot**, and choose a fresh screenshot of that step. Only ordinary Settings screenshots are appropriate; exclude passwords, OTPs, other private details and protected screens.
3. Review the screenshot yourself. You may tap a region and use existing on-device OCR where bundled, or open the existing vision preview and explicitly approve sending only the reviewed crop and the question to your configured relay. Nothing is automatically selected, copied, analyzed, shared or sent by a recipe.
4. Tap **I checked this step**. The current screenshot and old OCR/vision state are cleared. Repeat with a new screenshot. At the end **I checked the result** records only your confirmation; Arrow does not infer that headphones connected or that a setting changed.

A fresh import must have a current request generation and a different local decoded-pixel SHA-256 from any accepted picture used in the current recipe. The hash only distinguishes identical decoded images; a different image, metadata-independent resize, or edited picture is not proof that the screen reflects a real state change. The picker is reliable for returning to the same activity; Android's Share flow may start a new activity and therefore may not preserve an existing recipe. Activity recreation or process restart does not restore a session.

**Stop guide and clear screenshot** clears pending import/analysis eligibility, current screenshot and local recipe evidence. Each step expires after five minutes and the session expires after fifteen minutes. No user data, image fingerprints or step state are persisted by this feature. A request already approved and sent cannot be recalled.

## Test checklist

- Start both recipes independently. A screenshot already open before starting must not count. Try Next without an image, then choose one, check it manually and advance.
- Pick the same screenshot again; the recipe must reject it. Only a distinct import can enable the next confirmation. On final confirmation the UI must state completion is user-reported.
- Open a picker, cancel, or change task while a previous import is finishing. Old decode results must not reappear. Stop during local OCR or an unsent vision review and verify old UI results do not republish.
- Wait five minutes within a step or fifteen minutes in a session; resume and confirm the step is expired. Try a protected or credential screen only to verify that Arrow never attempts to capture it; do not supply its image.
- Existing screenshot import/crop and explicit Analyze/Share review remain independently available after Stop; local sample still works.
