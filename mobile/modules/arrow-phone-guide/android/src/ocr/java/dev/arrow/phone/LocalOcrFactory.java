package dev.arrow.phone;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

final class LocalOcrFactory {
    private LocalOcrFactory() {}

    static LocalOcrEngine create() {
        return new BundledOcr();
    }

    private static final class BundledOcr implements LocalOcrEngine {
        private final Handler main = new Handler(Looper.getMainLooper());

        @Override public boolean supportsDevanagari() {
            return DevanagariOcrFactory.available();
        }

        @Override public void recognize(Bitmap crop, boolean devanagari, Callback completion) {
            final TextRecognizer client = devanagari
                ? DevanagariOcrFactory.create()
                : TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
            try {
                InputImage input = InputImage.fromBitmap(crop, 0);
                client.process(input).addOnCompleteListener(command -> main.post(command), result -> {
                    String recognized = null;
                    try {
                        if (result.isSuccessful() && result.getResult() != null) {
                            recognized = result.getResult().getText();
                        }
                    } catch (RuntimeException ignored) {
                        // Do not expose model diagnostics or screenshot contents.
                    } finally {
                        closeQuietly(client);
                        completion.accept(recognized);
                    }
                });
            } catch (RuntimeException e) {
                closeQuietly(client);
                throw e;
            }
        }

        private static void closeQuietly(TextRecognizer client) {
            try { client.close(); } catch (RuntimeException ignored) {}
        }
    }
}
