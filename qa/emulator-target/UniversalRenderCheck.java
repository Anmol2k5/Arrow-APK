package dev.arrow.apk.drawing;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicReference;

/**
 * x86 instrumentation only. Reads *only* the Filament TextureView created below,
 * never any other application, screen, camera, microphone or device file.
 */
public final class UniversalRenderCheck {
    private static final int N=128;
    private static final long TIMEOUT=12_000;
    private static final String STATE="{\"playing\":false,\"projection\":\"perspective\"}";
    private static String scene(String firstColor) {
        return "{\"version\":1,\"id\":\"probe\",\"title\":\"Probe\",\"nodes\":["
            +node("strip",firstColor,"[-1,0,0]","[1.5,.38,.58]","[0,0,100]")
            +","+node("box","#00F858","[1,0,0]","[.55,.9,.7]","[0,0,0]")+"]}";
    }
    private static String node(String id,String color,String position,String scale,String spin) {
        // JSON has no leading-dot number notation.
        return ("{\"id\":\""+id+"\",\"name\":\""+id+"\",\"shape\":\"box\",\"color\":\""+color+
            "\",\"position\":"+position+",\"rotation\":[0,0,0],\"scale\":"+scale+
            ",\"visible\":true,\"opacity\":1,\"spin\":"+spin+"}").replace("[.","[0.").replace(",.",",0.");
    }
    private static TextureView texture(View view) {
        if(view instanceof TextureView) return (TextureView)view;
        if(view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) {
                TextureView v=texture(group.getChildAt(i)); if(v!=null)return v;
            }
        }
        return null;
    }
    private static final class Frame {
        final Bitmap bitmap;
        final boolean[] red=new boolean[N*N];
        int reds, greens;
        Frame(Bitmap image) {
            bitmap=image; int[] pixels=new int[N*N]; image.getPixels(pixels,0,N,0,0,N,N);
            for(int i=0;i<pixels.length;i++) {
                int c=pixels[i],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                if(r>g+22 && r>b+18){red[i]=true;reds++;}
                if(g>r+20 && g>b+12)greens++;
            }
        }
        int changed(Frame other) {
            int count=0;for(int i=0;i<red.length;i++)if(red[i]!=other.red[i])count++;return count;
        }
    }
    private interface Check { boolean accept(Frame frame); }
    private static Frame sample(Instrumentation ins,UniversalSurface view,AtomicReference<String> status,
                                Check check,String error) {
        long end=SystemClock.elapsedRealtime()+TIMEOUT;
        while(SystemClock.elapsedRealtime()<end) {
            if("software".equals(status.get())||"invalid".equals(status.get()))throw new AssertionError("U3D_GPU_UNAVAILABLE");
            AtomicReference<Bitmap> bitmap=new AtomicReference<>();
            ins.runOnMainSync(()->{
                TextureView t=texture(view);
                if(t!=null && t.isAvailable() && t.getWidth()>8 && t.getHeight()>8)bitmap.set(t.getBitmap(N,N));
            });
            if(bitmap.get()!=null){
                Frame f=new Frame(bitmap.get());
                if(check.accept(f))return f;
                f.bitmap.recycle();
            }
            SystemClock.sleep(80);
        }
        throw new AssertionError("U3D_"+error);
    }
    private static int processPssKb() {
        android.os.Debug.MemoryInfo m=new android.os.Debug.MemoryInfo();
        android.os.Debug.getMemoryInfo(m);return m.getTotalPss();
    }
    /** Observe presentation timestamps from this TextureView only. Polling can miss frames;
     * these are observed intervals from a synthetic animated AVD scene, not hardware FPS. */
    private static void sampleCadence(Instrumentation ins,UniversalSurface view,Bundle out) {
        long end=SystemClock.elapsedRealtime()+1600,last=0;
        java.util.ArrayList<Long> gaps=new java.util.ArrayList<>();
        while(SystemClock.elapsedRealtime()<end) {
            final long[] now={0};
            ins.runOnMainSync(()->{TextureView t=texture(view);
                if(t!=null && t.isAvailable() && t.getSurfaceTexture()!=null)
                    now[0]=t.getSurfaceTexture().getTimestamp();});
            if(now[0]>last){if(last>0)gaps.add((now[0]-last)/1_000_000);last=now[0];}
            SystemClock.sleep(8);
        }
        java.util.Collections.sort(gaps);
        out.putString("arrow_sampled_intervals",Integer.toString(gaps.size()));
        if(!gaps.isEmpty()){
            out.putString("arrow_sampled_p50_ms",Long.toString(gaps.get((gaps.size()-1)/2)));
            out.putString("arrow_sampled_p95_ms",Long.toString(gaps.get((int)Math.ceil(.95*gaps.size())-1)));
        }
    }
    public static Bundle run(Instrumentation ins,Activity home) {
        Bundle out=new Bundle();out.putString("arrow_before_pss_kib",Integer.toString(processPssKb()));
        for(int cycle=0;cycle<2;cycle++) {
            AtomicReference<UniversalSurface> attached=new AtomicReference<>();
            AtomicReference<String> status=new AtomicReference<>("pending");
            long start=SystemClock.elapsedRealtime();
            try {
                ins.runOnMainSync(()->{
                    UniversalSurface view=new UniversalSurface(home);
                    attached.set(view);
                    view.setListener(new UniversalSurface.Listener(){
                        public void onStatus(String s){status.set(s);}
                        public void onPick(String id){}
                    });
                    FrameLayout root=home.findViewById(android.R.id.content);
                    int size=Math.max(96,Math.min(400,Math.min(root.getWidth(),root.getHeight())));
                    root.addView(view,new FrameLayout.LayoutParams(size,size,Gravity.CENTER));
                    view.setScene(scene("#FF2118"));view.setState(STATE);
                });
                UniversalSurface view=attached.get();
                Frame first=sample(ins,view,status,f->f.reds>=18&&f.greens>=18,"FIRST_COLOR_PIXELS");
                if(cycle==0) {
                    out.putString("arrow_first_pixel_ms",Long.toString(SystemClock.elapsedRealtime()-start));
                    ByteArrayOutputStream png=new ByteArrayOutputStream();
                    if(!first.bitmap.compress(Bitmap.CompressFormat.PNG,100,png)||png.size()>96*1024)throw new AssertionError("U3D_PNG");
                    out.putString("arrow_synthetic_png",Base64.encodeToString(png.toByteArray(),Base64.NO_WRAP));
                    // Per-node euler velocity changes the shape silhouette, not just rendered text/status.
                    ins.runOnMainSync(()->view.setState("{\"playing\":true,\"projection\":\"perspective\",\"speed\":1}"));
                    Frame moving=sample(ins,view,status,f->f.reds>=18 && first.changed(f)>Math.max(12,first.reds/6),"ANIMATION_PIXELS");
                    moving.bitmap.recycle();sampleCadence(ins,view,out);
                    out.putString("arrow_during_pss_kib",Integer.toString(processPssKb()));
                    ins.runOnMainSync(()->{view.setState(STATE);view.setScene(scene("#0BEE54"));});
                    Frame edited=sample(ins,view,status,f->f.reds<first.reds/4 && f.greens>first.greens,"RECOLOR_PIXELS");
                    edited.bitmap.recycle();
                }
                first.bitmap.recycle();
            }finally {
                ins.runOnMainSync(()->{
                    UniversalSurface v=attached.get(); if(v==null)return;
                    v.release(); if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
                });
            }
        }
        out.putString("arrow_after_release_pss_kib",Integer.toString(processPssKb()));
        return out;
    }
    private static UniversalSurface findUniversal(View v) {
        if(v instanceof UniversalSurface)return (UniversalSurface)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){UniversalSurface s=findUniversal(g.getChildAt(i));if(s!=null)return s;}
        }return null;
    }
    /** The caller already verified the controlled public showcase title; sample only its child texture. */
    public static String showcasePng(Instrumentation ins,Activity home){
        AtomicReference<UniversalSurface> stage=new AtomicReference<>();
        ins.runOnMainSync(()->stage.set(findUniversal(home.findViewById(android.R.id.content))));
        if(stage.get()==null)throw new AssertionError("U3D_SHOWCASE_SURFACE");
        Frame img=sample(ins,stage.get(),new AtomicReference<>("pending"),f->{
            java.util.HashSet<Integer> colors=new java.util.HashSet<>();int changed=0;
            int bg=f.bitmap.getPixel(0,0);
            for(int y=0;y<N;y++)for(int x=0;x<N;x++){
                int c=f.bitmap.getPixel(x,y);
                if(Math.abs((c&255)-(bg&255))+Math.abs((c>>8&255)-(bg>>8&255))+Math.abs((c>>16&255)-(bg>>16&255))>48)changed++;
                colors.add(c&0x00f8f8f8);
            }return changed>80 && colors.size()>8;
        },"SHOWCASE_BLANK");
        try {
            ByteArrayOutputStream png=new ByteArrayOutputStream();
            if(!img.bitmap.compress(Bitmap.CompressFormat.PNG,100,png)||png.size()>96*1024)throw new AssertionError("U3D_SHOWCASE_PNG");
            return Base64.encodeToString(png.toByteArray(),Base64.NO_WRAP);
        }finally{img.bitmap.recycle();}
    }
    private UniversalRenderCheck(){}
}
