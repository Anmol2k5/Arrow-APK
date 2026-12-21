package dev.arrow.phone;

import android.graphics.Bitmap;
import java.util.function.Consumer;

/** Release the one-shot bitmap on completion. Only a coarse location can leave this class. */
public final class AgentVisualHint {
    private AgentVisualHint() {}
    /** In-memory guidance only; never a native action target. Bounds are window pixels. */
    public record Bounds(int left, int top, int right, int bottom) {}
    public record Evidence(String message, Bounds box, int width, int height) {}
    public static void locate(Bitmap bitmap,String query,Evidence localShapeHint,Consumer<Evidence> callback) {
        try {
            LocalOcrEngine engine=LocalOcrFactory.create();
            boolean hindi=query.codePoints().anyMatch(c->c>=0x900 && c<=0x97f);
            if(engine==null || (hindi && !engine.supportsDevanagari()) || !ScreenTextTargets.validQuery(query))
                throw new IllegalArgumentException();
            engine.recognize(bitmap,hindi,reading->{
                Evidence hint=localShapeHint==null?new Evidence("No unique match. Check the screen manually.",null,0,0):localShapeHint;
                try {
                    if(reading!=null) {
                        int w=bitmap.getWidth(), h=bitmap.getHeight();
                        ScreenTextTargets.Result result=ScreenTextTargets.find(query,reading.lines(),w,h);
                        if(result.state()==ScreenTextTargets.State.INVALID) hint=new Evidence("Visual evidence incomplete. Check the screen manually.",null,0,0);
                        if(result.state()==ScreenTextTargets.State.AMBIGUOUS) hint=new Evidence("Several text labels matched. Check the screen manually.",null,0,0);
                        if(result.state()==ScreenTextTargets.State.FOUND) {
                            ScreenTextTargets.Box b=result.box();
                            String row=new String[]{"upper","middle","lower"}[(b.top()+b.bottom())*3/(2*h)];
                            String col=new String[]{"left","center","right"}[(b.left()+b.right())*3/(2*w)];
                            hint=new Evidence("Text found in the "+row+" "+col+" of the window. Check the matching control before acting.",new Bounds(b.left(),b.top(),b.right(),b.bottom()),w,h);
                        }
                    }
                } catch (RuntimeException | OutOfMemoryError ignored) {
                    // A failed OCR parse never exposes diagnostics or leaves pixels retained.
                } finally {bitmap.recycle();}
                callback.accept(hint);
            });
        } catch(RuntimeException | OutOfMemoryError unavailable) {
            bitmap.recycle();
            callback.accept(localShapeHint==null?new Evidence("Visual lookup unavailable. Check the screen manually.",null,0,0):localShapeHint);
        }
    }
}
