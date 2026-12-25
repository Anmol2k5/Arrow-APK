-keepnames class dev.arrow.apk.OrganizerReminderModule
-keepnames class dev.arrow.apk.PhoneGuideModule
-keepnames class dev.arrow.apk.LocalAssistantVoice
-keepnames class dev.arrow.apk.clipboard.ArrowChatClipboardModule
-keepnames class dev.arrow.localmodel.ArrowLocalModelModule

-keepnames class dev.arrow.calccheck.ArrowCalculatorCheckModule
-keepnames class dev.arrow.apk.drawing.ArrowDrawingBoardModule

-keep class dev.arrow.apk.drawing.SketchRenderer {
    public <init>();
    public byte[] encode(java.lang.String,java.lang.String);
}

# Keep the name and boundary of the reachable local video decode path for post-R8 verification.
# Unused code can still be removed; the gate should then detect missing integration.
-keep,allowshrinking class dev.arrow.phone.LocalVideoDecoder {
    static android.graphics.Bitmap read(android.content.Context,android.net.Uri,long);
}
