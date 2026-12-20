package dev.arrow.phone;

import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions;

final class DevanagariOcrFactory {
    private DevanagariOcrFactory() {}
    static boolean available() { return true; }
    static TextRecognizer create() {
        return TextRecognition.getClient(new DevanagariTextRecognizerOptions.Builder().build());
    }
}
