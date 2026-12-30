# Sketch Studio on Android

In Sketch Studio tap **Draw by voice** on a blank board, or **Edit sketch by voice** on an existing drawing. Dictate one of these examples.

- “Draw a blue circle on the left then draw a red box on the right then connect the circle to the box.”
- “बाईं ओर गोला बनाओ फिर दाईं ओर वर्ग बनाओ फिर गोले से वर्ग तक तीर बनाओ।”

Check the preview, then apply once. A sequence adds up to six marks in order. If any instruction fails, the board stays unchanged. The new marks animate after approval unless reduced motion is enabled. Stop replay leaves the drawing intact. One undo removes the whole sequence.

**Select object** lets you drag the topmost mark under your finger. The preview tracks the gesture. Releasing commits one move, and interruption discards the preview. The mark keeps its original size and replay order.

New shape-to-shape connectors follow both named endpoints as you move or resize them, including after saving and reopening. Moving, rotating or duplicating an arrow itself makes that arrow independent; deleting an endpoint leaves the arrow in place. Undo restores the previous connection. Hand-drawn and older arrows stay independent. A move that leaves too little room between connected shapes is rejected. Connect two distinct boxes or ellipses with room between them. Use colors or ordinals like “first circle” to avoid ambiguous targets. Speech recognition depends on the Android device. The local editor handles these commands without sending them to the sketch generation provider.

For a phone check, repeat the examples, drag a mark while zoomed, undo and redo, then save, reopen and export PNG and SVG. Compare placement with the final frame of Replay sketch.
