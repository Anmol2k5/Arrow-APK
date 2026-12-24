# Canvas 3D

## Ask Buddy

With Buddy running and hands-free listening enabled, say “Hey Arrow, make a 3D aeroplane”. With tap-to-speak, tap Buddy and say the same command without the wake phrase. Arrow opens the model in the foreground. Drag to orbit or pinch to zoom.

“Explain electrical transformers in 3D” and “Explain AI transformers in 3D” start different three-step lessons. Each step highlights the relevant parts in cyan while Android reads the caption. If speech is unavailable the captions advance on a timer. Stop pauses the lesson. Replay starts it again.

![Aeroplane, step-down transformer and self-attention rendered by the Android mesh code on the JVM, with the second step highlighted below](buddy-3d.png)

These examples use local models. Other supported subjects include rockets, telescopes, gears, pistons, springs, cubes and water molecules. An unfamiliar model request opens a draft for review before anything is sent to ChatGPT. Speech recognition itself depends on the selected Android speech provider.

### While watching YouTube

On Android 13 or newer, enable Phone Agent. With Buddy running, open its options and enable **YouTube titles for 3D** for this session. With the video title visible in the official YouTube app, say “Explain this in 3D”. Only the supported title fields are checked locally. For example, “How electrical transformers work” picks the electrical lesson. A title like “Transformers” needs a more specific spoken request.

This is a topic match. Arrow does not read the playback position, audio, frames or transcript. YouTube layouts vary and some expose no readable title. If recognition fails, name the subject directly. Stopping Buddy clears the permission.

## Manual studio

Open **Skills → Sketch Studio → Canvas 3D** in the Android build.

![Three frames from the production mesh renderer on the JVM](canvas-3d.png)

Drag to orbit. Pinch to zoom. Tap Play to run the piston or spin the other models. Reset view restores the original camera and phase. Back to sketch leaves the 2D project unchanged.

For voice control, use Dictate inside the 3D view. Try “show water molecule”, “rotate right”, “zoom in”, “pause” or “घन दिखाओ”. Command matching runs locally. Dictation availability depends on Android speech recognition. Backgrounding stops motion and invalidates pending generation requests. Reduced motion disables playback.

## Renderer

The Java renderer projects closed triangle meshes onto a 448 × 448 buffer with reciprocal depth, directional light and specular highlights. A Kotlin worker coalesces pending camera updates. The 3D view uses the existing native Expo drawing surface. No new permissions or model downloads are needed.

The piston uses a slider-crank linkage with constant rod length. Water illustrates the bond angle, with illustrative sizes. The cube shows faces, edges and corners. The 3D viewer is separate from saved 2D drawings. File import, freeform generated meshes and 3D export are outside this version. Leaving Canvas 3D discards its models.

## Android checks

Start with a pen stroke. Enter Canvas 3D, press Play and watch the gold crank pin complete a revolution as the piston rises and falls. Check pause, orbit, pinch, reset and switching models. Return to verify that the stroke and undo history remain. Repeat with reduced motion, and check that leaving the app stops playback.

## Mechanical models

![Native JVM previews of the gear pair and spring](canvas-3d-mechanisms.png)

Say “show gears” or “स्प्रिंग दिखाओ” in Canvas 3D. Choose **Next step** for a 30° increment of the drive cycle. Stepping pauses playback. On the gear pair, the white marks show the 2:1 ratio over two driver revolutions. The tooth shapes and the spring compression are illustrative. Motion is prescribed, with no collision or load solver.

The tooth profile and helix centerline are adapted from [OpenClicky figure3d.js](https://github.com/prasanthsasikumar/openclicky/blob/3893bf7d2945db48fda401b67bd0a2b3c788d5ea/draw-stage/figure3d.js#L145-L162). Its [MIT notice](../mobile/modules/arrow-drawing-board/android/src/main/assets/licenses/OpenClicky-MIT.txt) ships in Android assets. Arrow generates the triangles directly and runs without Three.js, WebView or desktop services.

## Building models from parts

![Offline examples rendered on the JVM with Arrow’s native mesh code](canvas-assemblies.png)

Try **Rocket → Separate parts → Inspect parts**. Dictate “hide part two”, “show all”, “make part one blue” or “assemble”. Say “show telescope”, “draw a gold torus” or “draw a red saddle” for another local model. Previous model swaps the latest two assemblies. Separation shrinks pieces around their centers. Parts sharing the same center can still overlap.

On Android Overlay, **Build with AI** uses the experimental ChatGPT plan connection. Connect from Canvas, dictate or enter an idea, review it, then tap **Send and build**. The selected model receives your description and fixed shape instructions. Tap the model name to cycle through the returned models. New builds exclude prior model geometry. Neither request includes screenshots, microphone recordings or 2D drawings. Dictation uses Android's configured recognizer. Stop discards late replies. Leaving Canvas clears the Canvas sign-in session.

The native renderer accepts up to 18 parts from a fixed vocabulary of ten shapes and eight colors. Size, position and rotations are bounded integers. Invalid replies leave the previous model intact. The renderer builds indexed geometry locally, caches the last assembly and fits the camera on the visible bounds. It runs no provider-generated code. The uploaded desktop scripts and Windows binaries are excluded from the app and repository.

Local tests exercise the mesh and mock the ChatGPT exchange. The Android emulator covers the offline assembly controls. Testing a live account and real phone dictation is separate.

## Checking account access

Sign in from Canvas. Leaving Settings clears its separate in-memory session. After connecting, tap **Test 3D connection**. This uses a real request with a fixed public prompt, independent of drafts or drawings. A pass requires a complete reply containing the requested red sphere. The sphere preview uses the native renderer. A pass applies only to that request and model. A sign-in or model list alone cannot verify generation.

## Revising models

Open an assembly, choose **Edit with AI**, or dictate “add a second stage”. Review the visible parts and the instruction. **Send and build** shares only the visible geometry at its original size, alongside your edit request and format instructions. Check **Previous model** to restore the prior version including hidden parts. Stop or leaving the foreground discards pending results. It cannot retract an already sent request.
