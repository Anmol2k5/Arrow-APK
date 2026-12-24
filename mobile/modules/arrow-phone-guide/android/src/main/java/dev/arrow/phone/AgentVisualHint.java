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
                    if(reading==null || ScreenTextTargets.unsafeWindowText(reading.lines()) || ScreenTextTargets.unsafeTranscript(reading.text())) {
                        hint=new Evidence("Window could not be checked for private content. No mark shown.",null,0,0);
                    } else if(localShapeHint!=null && localShapeHint.box()==null) {
                        // Multiple matching shapes cannot be resolved by unrelated OCR.
                        hint=localShapeHint;
                    } else {
                        int w=bitmap.getWidth(), h=bitmap.getHeight();
                        ScreenTextTargets.Result result=ScreenTextTargets.find(query,reading.lines(),w,h);
                        if(result.state()==ScreenTextTargets.State.INVALID) hint=new Evidence("Visual evidence incomplete. Check the screen manually.",null,0,0);
                        if(result.state()==ScreenTextTargets.State.AMBIGUOUS) hint=new Evidence("Several text labels matched. Check the screen manually.",null,0,0);
                        if(result.state()==ScreenTextTargets.State.FOUND) {
                            ScreenTextTargets.Box b=result.box();
                            String row=new String[]{"upper","middle","lower"}[(b.top()+b.bottom())*3/(2*h)];
                            String col=new String[]{"left","center","right"}[(b.left()+b.right())*3/(2*w)];
                            Bounds shape=localShapeHint==null?null:localShapeHint.box();
                            if(shape!=null && !ScreenTextTargets.sameRegion(b,new ScreenTextTargets.Box(shape.left(),shape.top(),shape.right(),shape.bottom()))) {
                                hint=new Evidence("The text and icon point to different controls. No mark shown.",null,0,0);
                            } else hint=new Evidence("Text found in the "+row+" "+col+" of the window. Check the matching control before acting.",new Bounds(b.left(),b.top(),b.right(),b.bottom()),w,h);
                        }
                    }
                } catch (RuntimeException | OutOfMemoryError ignored) {
                    hint=new Evidence("Visual check incomplete. No mark shown.",null,0,0);
                } finally {bitmap.recycle();}
                callback.accept(hint);
            });
        } catch(RuntimeException | OutOfMemoryError unavailable) {
            bitmap.recycle();
            callback.accept(new Evidence("Visual lookup unavailable. Check the screen manually.",null,0,0));
        }
    }
}
