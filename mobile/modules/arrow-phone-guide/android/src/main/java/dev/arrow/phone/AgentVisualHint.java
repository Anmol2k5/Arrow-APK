package dev.arrow.phone;

import android.graphics.Bitmap;
import java.util.function.Consumer;

/** Release the one-shot bitmap on completion. Only a coarse location can leave this class. */
public final class AgentVisualHint {
    private AgentVisualHint() {}
    /** In-memory guidance only; never a native action target. Bounds are window pixels. */
    public record Bounds(int left, int top, int right, int bottom) {}
    public enum Basis { NONE, TEXT, SHAPE, BOTH, COLOR }
    public record Evidence(String message, Bounds box, int width, int height, Basis basis, int similarity) {
        // The older no-target constructor remains source-compatible, but no observation
        // can assert a successful visual target without naming its local evidence.
        public Evidence(String message, Bounds box, int width, int height) {
            this(message,box,width,height,Basis.NONE,0);
        }
        public boolean supported(){
            if(box==null || width<1 || height<1 || box.left()<0 || box.top()<0 ||
                box.right()>width || box.bottom()>height || box.left()>=box.right() || box.top()>=box.bottom())return false;
            return switch(basis) {
                case NONE -> false;
                case TEXT -> similarity==0;
                case SHAPE, BOTH -> similarity>=1 && similarity<=100;
                case COLOR -> similarity>=77 && similarity<=100;
            };
        }
        // This is bounded, static provenance, never an uploaded OCR transcript or a
        // calibrated probability of what tapping the control would do.
        public String basisNote(){
            if(!supported())return "No supported visual hint.";
            return switch(basis) {
                case COLOR -> "Semantic button and blue fill ("+similarity+"% of its sampled face). Its function is not verified.";
                case TEXT -> "One matching text label.";
                case SHAPE -> "Shape match only ("+similarity+"/100 template similarity).";
                case BOTH -> "Matching text and icon shape ("+similarity+"/100 template similarity).";
                default -> "No supported visual hint.";
            };
        }
    }
    public static void locate(Bitmap bitmap,String query,Evidence localShapeHint,Consumer<Evidence> callback) {
        try {
            LocalOcrEngine engine=LocalOcrFactory.create();
            boolean hindi=query.codePoints().anyMatch(c->c>=0x900 && c<=0x97f);
            if(engine==null || (hindi && !engine.supportsDevanagari()) || !ScreenTextTargets.validQuery(query))
                throw new IllegalArgumentException();
            engine.recognize(bitmap,hindi,reading->{
                Evidence hint;
                try {
                    int w=bitmap.getWidth(), h=bitmap.getHeight();
                    Bounds sb=localShapeHint==null?null:localShapeHint.box();
                    ScreenTextTargets.Box shape=sb==null?null:new ScreenTextTargets.Box(sb.left(),sb.top(),sb.right(),sb.bottom());
                    var guide=ScreenTextTargets.fuse(query,reading==null?null:reading.lines(),reading==null?null:reading.text(),
                        w,h,shape,localShapeHint!=null && sb==null);
                    // The words "blue button" cannot substitute for color pixels.
                    // Keep full-window OCR privacy and conflict gates even for color.
                    if("Blue button".equalsIgnoreCase(query)) {
                        hint=localShapeHint!=null && localShapeHint.basis()==Basis.COLOR &&
                             localShapeHint.supported() && ScreenTextTargets.colorRegion(guide,shape,localShapeHint.similarity(),
                                 localShapeHint.width(),localShapeHint.height(),w,h) ? localShapeHint :
                            new Evidence("No unique privacy-checked blue button. Nothing marked.",null,0,0);
                    } else switch(guide.state()){
                        case TEXT, BOTH -> {
                            var b=guide.box();
                            String row=new String[]{"upper","middle","lower"}[(b.top()+b.bottom())*3/(2*h)];
                            String col=new String[]{"left","center","right"}[(b.left()+b.right())*3/(2*w)];
                            boolean both=guide.state()==ScreenTextTargets.GuideState.BOTH;
                            hint=new Evidence("Text found in the "+row+" "+col+" of the window. Check the matching control before acting.",
                                new Bounds(b.left(),b.top(),b.right(),b.bottom()),w,h,
                                both?Basis.BOTH:Basis.TEXT,both?localShapeHint.similarity():0);
                        }
                        case SHAPE -> hint=localShapeHint;
                        case PRIVATE -> hint=new Evidence("Window could not be checked for private content. No mark shown.",null,0,0);
                        case CONFLICT -> hint=new Evidence("The text and icon point to different controls. No mark shown.",null,0,0);
                        case AMBIGUOUS -> hint=new Evidence("Several visual candidates matched. No mark shown.",null,0,0);
                        case INCOMPLETE -> hint=new Evidence("Visual evidence incomplete. Check the screen manually.",null,0,0);
                        default -> hint=new Evidence("No unique match. Check the screen manually.",null,0,0);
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
