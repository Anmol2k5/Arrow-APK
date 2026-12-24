package dev.arrow.apk.drawing;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.BitmapFactory;
import android.view.Surface;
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
    private static String scene(String firstColor) { return UniversalRenderProbeScene.scene(firstColor); }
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
        final boolean[] red=new boolean[N*N],green=new boolean[N*N];
        int reds, greens;
        Frame(Bitmap image) {
            bitmap=image; int[] pixels=new int[N*N]; image.getPixels(pixels,0,N,0,0,N,N);
            for(int i=0;i<pixels.length;i++) {
                int c=pixels[i],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                if(r>g+22 && r>b+18){red[i]=true;reds++;}
                if(g>r+20 && g>b+12){green[i]=true;greens++;}
            }
        }
        int greenShift(Frame other) {
            int count=0;for(int i=0;i<green.length;i++)if(green[i]!=other.green[i])count++;return count;
        }
        int changed(Frame other) {
            int count=0;for(int i=0;i<red.length;i++)if(red[i]!=other.red[i])count++;return count;
        }
    }
    private static String evidencePng(Frame frame) {
        ByteArrayOutputStream png=new ByteArrayOutputStream();
        if(!frame.bitmap.compress(Bitmap.CompressFormat.PNG,100,png)||png.size()>96*1024)
            throw new AssertionError("U3D_PNG");
        return Base64.encodeToString(png.toByteArray(),Base64.NO_WRAP);
    }
    private interface Check { boolean accept(Frame frame); }
    private static Frame sample(Instrumentation ins,UniversalSurface view,Check check,String error) {
        long start=SystemClock.elapsedRealtime(),end=start+TIMEOUT,previousStamp=0;
        int samples=0,stampSamples=0,stampChanges=0,stampRegressions=0,matchingFrames=0;
        while(SystemClock.elapsedRealtime()<end) {
            final long[] stamp={0};
            AtomicReference<Bitmap> bitmap=new AtomicReference<>();
            AtomicReference<String> current=new AtomicReference<>("pending");
            AtomicReference<String> reason=new AtomicReference<>("NONE");
            ins.runOnMainSync(()->{
                // Observe the real surface on the same UI turn as the readback.
                // The status listener is useful to the synthetic probe but the actual
                // product showcase has its own existing listener that we must not replace.
                current.set(view.rendererStatus());reason.set(view.failureCode());
                TextureView t=texture(view);
                if(t!=null&&t.isAvailable()&&t.getSurfaceTexture()!=null)stamp[0]=t.getSurfaceTexture().getTimestamp();
                if(view.isHardwareFramePresented()&&t!=null&&t.isAvailable()&&t.getWidth()>8&&t.getHeight()>8)
                    bitmap.set(t.getBitmap(N,N));
            });
            samples++;
            if(stamp[0]>0){
                stampSamples++;
                if(previousStamp>0&&stamp[0]!=previousStamp){stampChanges++;if(stamp[0]<previousStamp)stampRegressions++;}
                previousStamp=stamp[0];
            }
            // A failed parse/import and a software renderer are different regressions.
            // Neither can satisfy the mandatory GPU pixel gate, even if a previous
            // revision's TextureView pixels are still accessible.
            if("invalid".equals(current.get())||"software".equals(current.get())||"unavailable".equals(current.get())){
                if(bitmap.get()!=null)bitmap.get().recycle();
                sampleFailureEvidence(ins,error,start,samples,stampSamples,stampChanges,stampRegressions,matchingFrames);
                throw rendererAssertion(error+("invalid".equals(current.get())?"_INVALID_SCENE":"_GPU_UNAVAILABLE"),reason.get());
            }
            if(bitmap.get()!=null){
                matchingFrames++;
                Frame f=new Frame(bitmap.get());
                if(check.accept(f))return f;
                f.bitmap.recycle();
            }
            SystemClock.sleep(80);
        }
        sampleFailureEvidence(ins,error,start,samples,stampSamples,stampChanges,stampRegressions,matchingFrames);
        throw renderFailure(ins,view,error);
    }
    /** Only publish count-level facts from our synthetic TextureView. This observes,
     * but cannot force/dequeue frames or replace the authoritative presentation gate. */
    private static void sampleFailureEvidence(Instrumentation ins,String phase,long start,int samples,int stamped,int changed,int backwards,int frames){
        Bundle evidence=new Bundle();evidence.putString("arrow_probe_failure_phase",phase);
        evidence.putString("arrow_probe_elapsed_ms",Long.toString(SystemClock.elapsedRealtime()-start));
        evidence.putString("arrow_probe_polls",Integer.toString(samples));
        evidence.putString("arrow_probe_positive_timestamps",Integer.toString(stamped));
        evidence.putString("arrow_probe_timestamp_changes",Integer.toString(changed));
        evidence.putString("arrow_probe_timestamp_regressions",Integer.toString(backwards));
        evidence.putString("arrow_probe_hardware_readbacks",Integer.toString(frames));
        ins.sendStatus(1,evidence);
    }
    /** Only a fixed-format code from our surface, never an exception payload or scene data. */
    private static AssertionError renderFailure(Instrumentation ins,UniversalSurface view,String failure){
        AtomicReference<String> reason=new AtomicReference<>("NONE");
        ins.runOnMainSync(()->reason.set(view.failureCode()));
        return rendererAssertion(failure,reason.get());
    }
    private static AssertionError rendererAssertion(String failure,String code){
        if(code!=null&&!"NONE".equals(code)&&code.matches("[A-Z0-9_]{1,48}")&&failure.length()+1+code.length()<=96)
            return new AssertionError("U3D_"+failure+"_"+code);
        return new AssertionError("U3D_"+failure);
    }
    private static int processPssKb() {
        android.os.Debug.MemoryInfo m=new android.os.Debug.MemoryInfo();
        android.os.Debug.getMemoryInfo(m);return m.getTotalPss();
    }
    /** Observe presentation timestamps from this TextureView only. Polling can miss frames;
     * these are observed intervals from a synthetic animated AVD scene, not hardware FPS. */
    private static void sampleCadence(Instrumentation ins,UniversalSurface view,Bundle out) {
        long start=SystemClock.elapsedRealtime(),end=start+6000,firstStamp=0,last=0;
        int sampleMaxPss=processPssKb(); long nextMemSample=start+400;
        java.util.ArrayList<Long> gaps=new java.util.ArrayList<>();
        while(SystemClock.elapsedRealtime()<end) {
            final long[] now={0};
            ins.runOnMainSync(()->{TextureView t=texture(view);
                if(t!=null && t.isAvailable() && t.getSurfaceTexture()!=null)
                    now[0]=t.getSurfaceTexture().getTimestamp();});
            if(now[0]>last){
                if(last>0)gaps.add((now[0]-last)/1_000_000);
                else firstStamp=now[0];
                last=now[0];
            }
            long elapsed=SystemClock.elapsedRealtime();
            if(elapsed>=nextMemSample){sampleMaxPss=Math.max(sampleMaxPss,processPssKb());nextMemSample=elapsed+400;}
            if(elapsed-start>=1800 && gaps.size()>=2)break;
            SystemClock.sleep(8);
        }
        if(gaps.size()<2||last<=firstStamp)throw new AssertionError("U3D_ANIMATION_NO_SUSTAINED_PRESENTATION");
        out.putString("arrow_cadence_window_ms",Long.toString((last-firstStamp)/1_000_000));
        out.putString("arrow_animation_max_sample_pss_kib",Integer.toString(sampleMaxPss));
        java.util.Collections.sort(gaps);
        out.putString("arrow_sampled_intervals",Integer.toString(gaps.size()));
        if(!gaps.isEmpty()){
            out.putString("arrow_sampled_p50_ms",Long.toString(gaps.get((gaps.size()-1)/2)));
            out.putString("arrow_sampled_p95_ms",Long.toString(gaps.get((int)Math.ceil(.95*gaps.size())-1)));
        }
    }
    /** Independent, non-final checkpoints retain bounded numeric evidence when a later stage fails.
     * No screenshots, free text, or fake "PASS" return. The final instrumentation result still governs. */
    private static void checkpoint(Instrumentation ins,String name,Bundle source,String... keys){
        Bundle mini=new Bundle();mini.putString("arrow_render_checkpoint",name);
        for(String key:keys){String value=source.getString(key);
            if(value!=null&&value.matches("[0-9]{1,9}"))mini.putString(key,value);}
        ins.sendStatus(1,mini);
    }
    private interface UiCheck { boolean test(); }
    private static void awaitUi(Instrumentation ins,UiCheck check,String code) {
        long end=SystemClock.elapsedRealtime()+TIMEOUT;
        while(SystemClock.elapsedRealtime()<end) {
            final boolean[] result={false};ins.runOnMainSync(()->result[0]=check.test());
            if(result[0])return; SystemClock.sleep(60);
        }
        throw new AssertionError("U3D_"+code);
    }
    // Exercise exactly the product's presented-frame input to PNG export, without
    // granting file permissions or pretending that a user completed a SAF picker.
    private static void assertExport(Instrumentation ins,String raw,boolean allowed) {
        AtomicReference<Bitmap> shot=new AtomicReference<>();
        ins.runOnMainSync(()->shot.set(UniversalSurface.presentedBitmap(raw)));
        Bitmap b=shot.get();if(b==null){if(allowed)throw new AssertionError("U3D_EXPORT_NO_FRAME");return;}
        try{
            if(!allowed)throw new AssertionError("U3D_EXPORT_STALE_OR_HIDDEN");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(!b.compress(Bitmap.CompressFormat.PNG,100,bytes))throw new AssertionError("U3D_EXPORT_ENCODE");
            byte[] data=bytes.toByteArray();Bitmap reopened=BitmapFactory.decodeByteArray(data,0,data.length);
            if(reopened==null)throw new AssertionError("U3D_EXPORT_DECODE");
            try{
                int w=b.getWidth(),h=b.getHeight();
                if(reopened.getWidth()!=w||reopened.getHeight()!=h||w<8||h<8||w>1280||h>1280)
                    throw new AssertionError("U3D_EXPORT_DIMENSIONS");
                int[] original=new int[w],decoded=new int[w];
                for(int y=0;y<h;y++){
                    b.getPixels(original,0,w,0,y,w,1);reopened.getPixels(decoded,0,w,0,y,w,1);
                    if(!java.util.Arrays.equals(original,decoded))throw new AssertionError("U3D_EXPORT_ROUNDTRIP");
                }
            }finally{reopened.recycle();}
        }finally{b.recycle();}
    }
    // Use the actual numeric camera bookmark API; an obsolete scene, offscreen
    // view, malformed numeric array, or a frame not yet presented must fail closed.
    private static String bookmark(Instrumentation ins,String raw,String projection) {
        AtomicReference<String> saved=new AtomicReference<>();
        awaitUi(ins,()->{String data=UniversalSurface.cameraBookmark(raw);
            if(data==null)return false;
            try{org.json.JSONObject o=new org.json.JSONObject(data);
                if(o.getInt("version")!=1||!projection.equals(o.getString("projection"))||o.getJSONArray("view").length()!=7)return false;
            }catch(org.json.JSONException bad){throw new AssertionError("U3D_BOOKMARK_SCHEMA",bad);}
            saved.set(data);return true;
        },"BOOKMARK_NOT_PRESENTED");
        return saved.get();
    }
    private static void restoreBookmark(Instrumentation ins,String raw,String valid){
        boolean[] wrong={true},noise={true},restored={false};
        ins.runOnMainSync(()->{
            wrong[0]=UniversalSurface.cameraBookmark(scene("#002211"))!=null||UniversalSurface.restoreCamera(scene("#002211"),valid);
            noise[0]=UniversalSurface.restoreCamera(raw,"{\"version\":1,\"projection\":\"perspective\",\"view\":[0,0,0,1,1,0,999999]}");
            restored[0]=UniversalSurface.restoreCamera(raw,valid);});
        if(wrong[0]||noise[0]||!restored[0])throw new AssertionError("U3D_BOOKMARK_SCOPE_OR_RESTORE");
    }
    /** Rotate alone can preserve a square TextureView. Change its real layout width
     * explicitly to exercise the native swap-chain size callback and a second aspect. */
    private static void resizeAndReturn(Instrumentation ins,UniversalSurface view,Frame original,String raw){
        int[] before={0,0};
        ins.runOnMainSync(()->{before[0]=view.getWidth();before[1]=view.getHeight();});
        if(before[0]<96||before[1]<96)throw new AssertionError("U3D_RESIZE_INITIAL_DIMENSIONS");
        int narrower=Math.max(64,before[0]*3/4);
        if(narrower>=before[0])throw new AssertionError("U3D_RESIZE_UNCHANGED");
        try{
            ins.runOnMainSync(()->view.setLayoutParams(new FrameLayout.LayoutParams(narrower,before[1],Gravity.CENTER)));
            awaitUi(ins,()->matchesDimensions(view,narrower,before[1]),"RESIZE_NOT_APPLIED");
            sample(ins,view,f->f.reds>=18&&f.greens>=18,"RESIZED_PIXELS").bitmap.recycle();
            assertExport(ins,raw,true);
        }finally{
            ins.runOnMainSync(()->view.setLayoutParams(new FrameLayout.LayoutParams(before[0],before[1],Gravity.CENTER)));
        }
        awaitUi(ins,()->matchesDimensions(view,before[0],before[1]),"RESIZE_RESTORE_DIMENSIONS");
        sample(ins,view,f->f.reds>=18&&f.greens>=18&&original.changed(f)<Math.max(20,original.reds/6),
                "RESIZE_RESTORED_PIXELS").bitmap.recycle();
        assertExport(ins,raw,true);
    }
    private static boolean matchesDimensions(UniversalSurface view,int w,int h){
        TextureView t=texture(view);
        return view.getWidth()==w&&view.getHeight()==h&&t!=null&&t.isAvailable()&&t.getWidth()==w&&t.getHeight()==h;
    }
    private static void rotateAndReturn(Instrumentation ins,Activity home,UniversalSurface view,
                                        AtomicReference<String> status) {
        UiAutomation ui=ins.getUiAutomation();
        int old=home.getWindowManager().getDefaultDisplay().getRotation();
        int next=old==Surface.ROTATION_90?Surface.ROTATION_0:Surface.ROTATION_90;
        try{
            if(!ui.setRotation(next))throw new AssertionError("U3D_ROTATION_REQUEST");
            awaitUi(ins,()->home.getWindowManager().getDefaultDisplay().getRotation()==next &&
                    view.isAttachedToWindow()&&view.isShown(),"ROTATION_NOT_APPLIED");
            sample(ins,view,f->f.reds>=18&&f.greens>=18,"ROTATION_PIXELS").bitmap.recycle();
        }finally{
            if(!ui.setRotation(old))throw new AssertionError("U3D_ROTATION_RESTORE");
            awaitUi(ins,()->home.getWindowManager().getDefaultDisplay().getRotation()==old,"ROTATION_RESTORE");
            ui.setRotation(UiAutomation.ROTATION_UNFREEZE);
        }
    }
    private static void backgroundAndReturn(Instrumentation ins,Activity home,UniversalSurface view,
                                            AtomicReference<String> status,String raw) {
        // Move this synthetic Arrow task behind the launcher; no other app's text or pixels are read.
        boolean[] moved={false};ins.runOnMainSync(()->moved[0]=home.moveTaskToBack(true));
        if(!moved[0])throw new AssertionError("U3D_BACKGROUND_REQUEST");
        awaitUi(ins,()->view.getWindowVisibility()!=View.VISIBLE,"BACKGROUND_NOT_HIDDEN");
        assertExport(ins,raw,false);
        boolean[] hiddenBookmark={true};
        ins.runOnMainSync(()->hiddenBookmark[0]=UniversalSurface.cameraBookmark(raw)!=null);
        if(hiddenBookmark[0])throw new AssertionError("U3D_BOOKMARK_HIDDEN");
        // Real task background above; simulated Android memory-pressure callback.
        // Deliver to the Application, not directly to a renderer/private test hook.
        ins.runOnMainSync(()->home.getApplication().onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN));
        String component=home.getComponentName().flattenToString();
        if(!"com.arrowcompanion.apk".equals(home.getPackageName())||!component.matches("[a-zA-Z0-9_./$]+"))
            throw new AssertionError("U3D_OWN_COMPONENT");
        // getTargetContext().startActivity may be blocked from the background.
        // The disposable test shell brings back the already existing user task.
        try(android.os.ParcelFileDescriptor fd=ins.getUiAutomation().executeShellCommand(
               "am start -W --activity-reorder-to-front --activity-single-top -n "+component);
            java.io.InputStream input=new android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)){
            byte[] buf=new byte[512];for(int total=0,n;total<8192&&(n=input.read(buf))>0;total+=n){ }
        }catch(java.io.IOException e){throw new AssertionError("U3D_FOREGROUND_LAUNCH",e);}
        awaitUi(ins,()->view.isAttachedToWindow()&&view.isShown()&&view.getWindowVisibility()==View.VISIBLE,"FOREGROUND_NOT_RESTORED");
        sample(ins,view,f->f.reds>=18&&f.greens>=18,"FOREGROUND_PIXELS").bitmap.recycle();
        awaitUi(ins,()->"ready".equals(status.get()),"FOREGROUND_NOT_PRESENTED");
        assertExport(ins,raw,true);
    }
    public static Bundle run(Instrumentation ins,Activity home) {
        // Validate exactly the probe data against the *device* parser first. The real
        // TextureView still must independently produce and present the expected pixels.
        UniversalAssetGuard.Verified fixture;
        try{fixture=UniversalRenderProbeScene.verify("#FF2118",UniversalSurface.quality(home));}
        catch(Exception invalid){throw new AssertionError("U3D_FIXTURE_ANDROID_PARSE",invalid);}
        Bundle out=new Bundle();out.putString("arrow_before_pss_kib",Integer.toString(processPssKb()));
        out.putString("arrow_fixture_meshes",Integer.toString(fixture.meshes));
        out.putString("arrow_fixture_triangles",Integer.toString(fixture.triangles));
        out.putString("arrow_fixture_glb_bytes",Integer.toString(fixture.glb.length));
        for(int cycle=0;cycle<2;cycle++) {
            AtomicReference<UniversalSurface> attached=new AtomicReference<>();
            AtomicReference<String> status=new AtomicReference<>("pending");
            long start=SystemClock.elapsedRealtime();
            try {
                ins.runOnMainSync(()->{
                    UniversalSurface view=new UniversalSurface(home);
                    attached.set(view);view.setExportable(true);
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
                Frame first=sample(ins,view,f->f.reds>=18&&f.greens>=18,"FIRST_COLOR_PIXELS");
                if(cycle==0) {
                    out.putString("arrow_first_pixel_ms",Long.toString(SystemClock.elapsedRealtime()-start));
                    checkpoint(ins,"INITIAL_TWO_COLOR_FRAME",out,"arrow_first_pixel_ms","arrow_before_pss_kib","arrow_fixture_meshes","arrow_fixture_triangles","arrow_fixture_glb_bytes");
                    out.putString("arrow_synthetic_png",evidencePng(first));
                    awaitUi(ins,()->"ready".equals(status.get()),"FIRST_PRESENTATION");
                    assertExport(ins,scene("#FF2118"),true);
                    assertExport(ins,scene("#0BEE54"),false);
                    String originalCamera=bookmark(ins,scene("#FF2118"),"perspective");
                    // Static scene, motion disabled: only a changed camera can move its silhouette.
                    ins.runOnMainSync(()->view.setState("{\"playing\":false,\"projection\":\"orthographic\",\"reducedMotion\":true,\"focus\":\"strip\"}"));
                    Frame focus=sample(ins,view,f->f.reds>=18 && first.changed(f)>Math.max(20,first.reds/5),"CAMERA_FOCUS_PIXELS");
                    out.putString("arrow_focused_png",evidencePng(focus));
                    String focusedCamera=bookmark(ins,scene("#FF2118"),"orthographic");
                    ins.runOnMainSync(()->view.setState("{\"playing\":false,\"projection\":\"perspective\",\"reducedMotion\":true,\"reset\":1}"));
                    Frame reset=sample(ins,view,f->f.reds>=18 && f.greens>=18 && first.changed(f)<Math.max(20,first.reds/6),"CAMERA_RESTORE_PIXELS");
                    reset.bitmap.recycle();
                    bookmark(ins,scene("#FF2118"),"perspective"); // guard exact presentation after reset
                    restoreBookmark(ins,scene("#FF2118"),focusedCamera);
                    sample(ins,view,f->f.reds>=18 && first.changed(f)>Math.max(20,first.reds/5)
                        && focus.changed(f)<Math.max(12,focus.reds/12),"BOOKMARK_RESTORED_PIXELS").bitmap.recycle();
                    bookmark(ins,scene("#FF2118"),"orthographic");
                    restoreBookmark(ins,scene("#FF2118"),originalCamera);
                    sample(ins,view,f->f.reds>=18 && f.greens>=18 && first.changed(f)<Math.max(20,first.reds/6),
                            "BOOKMARK_ORIGINAL_PIXELS").bitmap.recycle();
                    focus.bitmap.recycle();out.putString("arrow_bookmark_pixels","PASS");
                    resizeAndReturn(ins,view,first,scene("#FF2118"));
                    out.putString("arrow_surface_resize","PASS");
                    checkpoint(ins,"RESIZE_AND_CAMERA_VERIFIED",out);
                    rotateAndReturn(ins,home,view,status);
                    backgroundAndReturn(ins,home,view,status,scene("#FF2118"));
                    out.putString("arrow_rotation_background","PASS");
                    // Per-node euler velocity changes the shape silhouette, not just rendered text/status.
                    ins.runOnMainSync(()->view.setState("{\"playing\":true,\"projection\":\"perspective\",\"speed\":1}"));
                    Frame moving=sample(ins,view,f->f.reds>=18 && first.changed(f)>Math.max(12,first.reds/6),"ANIMATION_PIXELS");
                    moving.bitmap.recycle();sampleCadence(ins,view,out);
                    out.putString("arrow_during_pss_kib",Integer.toString(processPssKb()));
                    checkpoint(ins,"SUSTAINED_ANIMATION",out,"arrow_during_pss_kib","arrow_sampled_intervals","arrow_cadence_window_ms","arrow_sampled_p50_ms","arrow_sampled_p95_ms","arrow_animation_max_sample_pss_kib");
                    ins.runOnMainSync(()->{view.setState(STATE);view.setScene(scene("#0BEE54"));});
                    Frame edited=sample(ins,view,f->f.reds<first.reds/4 && f.greens>first.greens,"RECOLOR_PIXELS");
                    out.putString("arrow_recolored_png",evidencePng(edited));edited.bitmap.recycle();
                    awaitUi(ins,()->"ready".equals(status.get()),"REVISION_PRESENTATION");
                    assertExport(ins,scene("#FF2118"),false);
                    assertExport(ins,scene("#0BEE54"),true);
                    // Export with the production encoder, re-open through the bounded import
                    // parser and app-private digest cache, then require the red pixels to
                    // return on the new gltfio-backed asset. Do not claim a SAF UI test.
                    String handle;
                    try{
                        byte[] bytes=UniversalGlb.encodeForExport(scene("#FF2118"),1);
                        UniversalAssetGuard.Verified asset=UniversalAssetGuard.inspect(bytes);
                        handle=UniversalAssetFiles.store(home,asset);
                        if(!java.util.Arrays.equals(UniversalAssetFiles.read(home,handle),asset.glb))throw new AssertionError("U3D_CACHE_ROUNDTRIP");
                    }catch(java.io.IOException e){throw new AssertionError("U3D_CACHE_READ",e);}
                    ins.runOnMainSync(()->view.setAsset(handle));
                    Frame reopen=sample(ins,view,f->f.reds>=18&&f.greens>=18,"GLB_REOPEN_PIXELS");
                    out.putString("arrow_reopened_png",evidencePng(reopen));reopen.bitmap.recycle();
                    awaitUi(ins,()->"ready".equals(status.get()),"IMPORTED_ASSET_NOT_PRESENTED");
                    assertExport(ins,"asset:"+handle,true);
                    out.putString("arrow_exported_glb_reopen","PASS");
                    String rig;
                    try{
                        byte[] raw=UniversalAssetFiles.bounded(home.getAssets().open("catalog/joint-animation.gltf"),64*1024);
                        if(!"ab50835c678af3c6eb4335ba0a50d462300ee198fe307dbf886e74d6a2501ff9".equals(UniversalAssetFiles.sha(raw)))
                            throw new AssertionError("U3D_RIG_FIXTURE_IDENTITY");
                        rig=UniversalAssetFiles.store(home,UniversalAssetGuard.inspect(raw));
                    }catch(java.io.IOException e){throw new AssertionError("U3D_RIG_LOAD",e);}
                    // Controlled attributed CC0 two-joint ribbon: no morphs, scripts or remote media.
                    ins.runOnMainSync(()->{view.setAsset(rig);view.setState(STATE);});
                    Frame straight=sample(ins,view,f->f.reds<3&&f.greens>=48,"RIG_FIRST");
                    ins.runOnMainSync(()->view.setState("{\"playing\":true,\"projection\":\"perspective\",\"speed\":1}"));
                    Frame bent=sample(ins,view,f->f.reds<3&&f.greens>=48&&straight.greenShift(f)>Math.max(24,straight.greens/16),"RIG_ANIMATION");
                    out.putString("arrow_straight_png",evidencePng(straight));out.putString("arrow_bent_png",evidencePng(bent));
                    straight.bitmap.recycle();bent.bitmap.recycle();
                    ins.runOnMainSync(()->view.setState(STATE));SystemClock.sleep(300);
                    Frame held=sample(ins,view,f->f.reds<3&&f.greens>=48,"RIG_PAUSE");
                    SystemClock.sleep(550);
                    Frame later=sample(ins,view,f->f.reds<3&&f.greens>=48,"RIG_HELD");
                    if(held.greenShift(later)>Math.max(8,held.greens/100))throw new AssertionError("U3D_RIG_MOVED_AFTER_PAUSE");
                    held.bitmap.recycle();later.bitmap.recycle();out.putString("arrow_rig_pause","PASS");
                    // A prepared model arriving late cannot revive a cleared stage.
                    ins.runOnMainSync(()->{view.setScene(scene("#EA2211"));view.setScene("");});
                    ins.waitForIdleSync();SystemClock.sleep(200);ins.waitForIdleSync();
                    awaitUi(ins,()->"idle".equals(status.get()),"STOP_PENDING_BUILD");
                    assertExport(ins,scene("#EA2211"),false);
                    assertExport(ins,scene("#0BEE54"),false);
                    out.putString("arrow_scene_stop","PASS");
                    out.putString("arrow_png_roundtrip","PASS");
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
        Frame img=sample(ins,stage.get(),f->{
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
