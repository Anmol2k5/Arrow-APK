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
