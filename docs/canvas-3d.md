# Canvas 3D

Open **Skills → Sketch Studio → Canvas 3D** in the Android build.

![Three frames from the production mesh renderer on the JVM](canvas-3d.png)

Drag to orbit. Pinch to zoom. Tap Play to run the piston or spin the other models. Reset view restores the original camera and phase. Back to sketch leaves the 2D project unchanged.

For voice control, use Dictate inside the 3D view. Try “show water molecule”, “rotate right”, “zoom in”, “pause” or “घन दिखाओ”. Command matching runs locally. Dictation availability depends on Android speech recognition. Backgrounding leaves the viewer. Reduced motion disables playback.

## Renderer

The Java renderer projects closed triangle meshes onto a 448 × 448 buffer with reciprocal depth, directional light and specular highlights. A Kotlin worker coalesces pending camera updates. The 3D view uses the existing native Expo drawing surface. No new permissions or model downloads are needed.

The piston uses a slider-crank linkage with constant rod length. Water illustrates the bond angle, with illustrative sizes. The cube shows faces, edges and corners. The five built-in scenes are separate from saved 2D drawings. Arbitrary generated meshes, file import and 3D export are outside this version.

## Android checks

Start with a pen stroke. Enter Canvas 3D, press Play and watch the gold crank pin complete a revolution as the piston rises and falls. Check pause, orbit, pinch, reset and switching models. Return to verify that the stroke and undo history remain. Repeat with reduced motion, and check that leaving the app stops playback.

## Mechanical models

![Native JVM previews of the gear pair and spring](canvas-3d-mechanisms.png)

Say “show gears” or “स्प्रिंग दिखाओ” in Canvas 3D. Choose **Next step** for a 30° increment of the drive cycle. Stepping pauses playback. On the gear pair, the white marks show the 2:1 ratio over two driver revolutions. The tooth shapes and the spring compression are illustrative. Motion is prescribed, with no collision or load solver.

The tooth profile and helix centerline are adapted from [OpenClicky figure3d.js](https://github.com/prasanthsasikumar/openclicky/blob/3893bf7d2945db48fda401b67bd0a2b3c788d5ea/draw-stage/figure3d.js#L145-L162). Its [MIT notice](../mobile/modules/arrow-drawing-board/android/src/main/assets/licenses/OpenClicky-MIT.txt) ships in Android assets. Arrow generates the triangles directly and runs without Three.js, WebView or desktop services.
