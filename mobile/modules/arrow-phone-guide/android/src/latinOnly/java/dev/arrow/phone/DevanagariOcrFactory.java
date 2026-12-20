package dev.arrow.phone;

import com.google.mlkit.vision.text.TextRecognizer;

final class DevanagariOcrFactory {
    private DevanagariOcrFactory() {}
    static boolean available() { return false; }
    static TextRecognizer create() { throw new IllegalStateException("Devanagari not bundled."); }
}
