package dev.arrow.phone;

import android.graphics.Bitmap;

/** Optional bundled, on-device OCR. The caller retains the selected bitmap until completion. */
interface LocalOcrEngine {
    interface Callback {
        /** Called once on the Android main thread; null denotes a recognition failure. */
        void accept(String text);
    }

    boolean supportsDevanagari();
    void recognize(Bitmap crop, boolean devanagari, Callback completion);
}
