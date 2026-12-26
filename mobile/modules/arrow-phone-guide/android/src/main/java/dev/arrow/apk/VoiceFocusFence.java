package dev.arrow.apk;

/** One main-thread foreground voice request. A transient loss is terminal;
 * regained focus or callbacks queued before cleanup cannot revive this owner. */
final class VoiceFocusFence {
    private Runnable loss;
    VoiceFocusFence(Runnable onLost){loss=onLost;}
    void close(){loss=null;}
    void changed(boolean focused){
        if(focused)return;
        Runnable stop=loss;
        close();
        if(stop!=null)stop.run();
    }
}
