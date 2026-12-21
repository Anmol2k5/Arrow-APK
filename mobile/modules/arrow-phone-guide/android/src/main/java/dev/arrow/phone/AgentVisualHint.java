package dev.arrow.phone;

import android.graphics.Bitmap;
import java.util.function.Consumer;

/** Release the one-shot bitmap on completion. Only a coarse location can leave this class. */
public final class AgentVisualHint {
    private AgentVisualHint() {}
    public static void locate(Bitmap bitmap,String query,Consumer<String> callback) {
        locate(bitmap,query,null,callback);
    }
    public static void locate(Bitmap bitmap,String query,String localShapeHint,Consumer<String> callback) {
        try {
            LocalOcrEngine engine=LocalOcrFactory.create();
            boolean hindi=query.codePoints().anyMatch(c->c>=0x900 && c<=0x97f);
            if(engine==null || (hindi && !engine.supportsDevanagari()) || !ScreenTextTargets.validQuery(query))
                throw new IllegalArgumentException();
            engine.recognize(bitmap,hindi,reading->{
                String hint=localShapeHint==null?"No unique match. Check the screen manually.":localShapeHint;
                try {
                    if(reading!=null) {
                        int w=bitmap.getWidth(), h=bitmap.getHeight();
                        ScreenTextTargets.Result result=ScreenTextTargets.find(query,reading.lines(),w,h);
                        if(result.state()==ScreenTextTargets.State.AMBIGUOUS) hint="Several text labels matched. Check the screen manually.";
                        if(result.state()==ScreenTextTargets.State.FOUND) {
                            ScreenTextTargets.Box b=result.box();
                            String row=new String[]{"upper","middle","lower"}[(b.top()+b.bottom())*3/(2*h)];
                            String col=new String[]{"left","center","right"}[(b.left()+b.right())*3/(2*w)];
                            hint="Text found in the "+row+" "+col+" of the window. Check it yourself. No tap was sent.";
                        }
                    }
                } catch (RuntimeException | OutOfMemoryError ignored) {
                    // A failed OCR parse never exposes diagnostics or leaves pixels retained.
                } finally {bitmap.recycle();}
                callback.accept(hint);
            });
        } catch(RuntimeException | OutOfMemoryError unavailable) {
            bitmap.recycle();
            callback.accept(localShapeHint==null?"Visual lookup unavailable. Check the screen manually.":localShapeHint);
        }
    }
}
