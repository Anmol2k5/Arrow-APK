package dev.arrow.phone;

/** No native OCR dependency in the plain-Java, Guide-only build. */
final class LocalOcrFactory {
    private LocalOcrFactory() {}
    static LocalOcrEngine create() { return null; }
}
