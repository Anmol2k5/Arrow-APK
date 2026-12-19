# Ask about a camera photo

On Android 13+ open **This Phone → Phone Guide → Take a photo for a question**.
An Android camera app opens visibly. Its small returned preview is shown in
Arrow before you choose **Use this photo** or **Discard**. Use the crop tool
for local text recognition, or review the crop, question and configured
relay before sending. Taking or keeping a photo does not start a provider
request, share it with a contact or save it in Arrow's history.

The combined APK already declares camera access for QR pairing. Android may
require you to grant it before launching a camera intent. The permission prompt
does not start capture: tap Take a photo again. The standalone Guide does not
declare camera access. For this feature Arrow never opens the sensor, requests a full image,
allocate an output URI, inspect a gallery, read GPS metadata, or access video.
The external camera app controls its own data handling. Some cameras return
no preview, or a preview too small for OCR; use **Pick screenshot** to import
a user-selected, higher-resolution image. Process restart, changing the
selected input, reusing a callback, dismissal, or timeout invalidates the
review. A photo cannot supply evidence for a guided screen change.

Manual device check: capture a benign printed label, choose Discard and verify
the old selection is intact. Retake, choose Use, crop the label, select local
OCR and confirm no provider call was requested. Before consenting to send
the crop, leave Arrow and ensure the previous review cannot send it. The
separate camera app, display, and OCR quality need a physical-device check.

Platform reference: [Android camera intent thumbnail contract](https://developer.android.com/media/camera/camera-deprecated/photobasics#get-the-thumbnail).
