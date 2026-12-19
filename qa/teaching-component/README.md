# Teaching whiteboard component check
Requires Node 24 and the dependencies in mobile installed via npm ci. Run:
```sh
cd qa/teaching-component && npm ci --ignore-scripts && npm test
```
This isolated React renderer exercises the actual screen components and user controls with substitute React Native host surfaces. It does not make network requests or test Android drawing pixels, TTS, gestures on real hardware, or a deployed model. No packages here ship in the APK.

Run `node check-sketch.cjs` from the same directory for Sketch Studio drawing, brush and eraser, undo/redo, local library, and both export handoffs. Native file I/O is substituted; this test does not validate exported files from a device.
