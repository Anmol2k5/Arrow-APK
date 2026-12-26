package dev.arrow.apk.drawing;
/** Actual ARGB_8888 readback dimensions for the selected operation. Never read
 * more pixels than needed; never upscale a small viewport or fabricate an empty capture. */
final class UniversalCaptureSize {
    final int width,height;
    private UniversalCaptureSize(int width,int height){this.width=width;this.height=height;}
    static UniversalCaptureSize of(int w,int h,boolean preview){
        if(w<=0||h<=0)return null;
        final int limit=preview?160:1280,max=Math.max(w,h);
        if(max<=limit)return new UniversalCaptureSize(w,h);
        // 64-bit integer arithmetic preserves aspect ratio rounded down, including
        // extremely tall/narrow surfaces, without overflow or a zero dimension.
        return new UniversalCaptureSize(Math.max(1,(int)((long)w*limit/max)),Math.max(1,(int)((long)h*limit/max)));
    }
}
