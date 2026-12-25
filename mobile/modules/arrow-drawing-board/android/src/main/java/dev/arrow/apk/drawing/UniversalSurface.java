package dev.arrow.apk.drawing;

import android.app.ActivityManager;
import android.content.Context;
import android.content.ComponentCallbacks2;
import android.content.res.Configuration;
import android.graphics.*;


import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.FrameLayout;
import org.json.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;

/** Standalone native interactive view, usable in Expo and in an authorized WindowManager card. */
public final class UniversalSurface extends FrameLayout implements TextureView.SurfaceTextureListener,Choreographer.FrameCallback {
    public interface Listener { void onStatus(String status); void onPick(String id); }
    private static WeakReference<UniversalSurface> latest=new WeakReference<>(null);
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORKER=new ThreadPoolExecutor(1,2,8,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->{
        Thread t=new Thread(r,"Arrow3D-worker");t.setDaemon(true);return t;
    },new ThreadPoolExecutor.AbortPolicy());
    static {WORKER.allowCoreThreadTimeOut(true);}
    private final TextureView texture; private final Markers markers; private final UniversalOrbit orbit=new UniversalOrbit();
    private final double[] eye=new double[3];
    private final int quality;
    private Listener listener;
    private String raw="", loaded="",status="idle",focus="";
    // Bounded, local-only diagnostic values for synthetic native device checks.
    // Never retain/log exception messages, paths, user identifiers or scene data.
    private volatile String lastFailure="NONE";
    private String fallbackCause="NONE";
    String failureCode(){return lastFailure;}
    String rendererStatus(){return status;}
    boolean isHardwareFramePresented(){
        return Looper.myLooper()==Looper.getMainLooper()&&runnable()&&gpu!=null&&!fallback&&presented&&
            "ready".equals(status)&&loaded.equals(raw)&&surface!=null&&surface.isValid()&&activeTexture!=null&&
            activeTexture==texture.getSurfaceTexture();
    }
    private static String failureKind(Throwable error){
        if(error instanceof OutOfMemoryError)return "OOM";
        if(error instanceof LinkageError)return "LINKAGE";
        if(error instanceof JSONException)return "JSON";
        if(error instanceof java.io.IOException)return "IO";
        if(error instanceof IllegalArgumentException)return "ARGUMENT";
        if(error instanceof IllegalStateException)return "STATE";
        if(error instanceof SecurityException)return "SECURITY";
        return "RUNTIME";
    }
    private void fail(String result,String reason){lastFailure=reason;report(result);}
    private String gpuFailure(String defaultStage,Throwable error){
        // Capture the native stage *before* releasing the renderer on failure.
        // Only internally assigned fixed enums are allowed, never error text.
        String stage=gpu==null?defaultStage:gpu.diagnosticStage();
        return "GPU_"+stage+"_"+failureKind(error);
    }
    private final LinkedHashSet<String> highlights=new LinkedHashSet<>();
    private UniversalPrepared model; private Future<?> build,softJob;
    private UniversalFilament gpu;private Surface surface;private SurfaceTexture activeTexture;
    private Bitmap softImage;private int[] softHits;private boolean fallback,softwareBusy;
    private boolean callbacksRegistered,lowMemory;
    private UniversalSoftware spareRaster;
    private float[][] spareMatrices;
    private final Runnable suspendIfHidden=()->{if(!visibleStage())suspendRenderer();};
    private final ComponentCallbacks2 memoryCallbacks=new ComponentCallbacks2(){
        @Override public void onConfigurationChanged(Configuration ignored){}
        @Override public void onLowMemory(){trim(true);}
        @Override public void onTrimMemory(int level){
            if(level>=TRIM_MEMORY_UI_HIDDEN&&!visibleStage())suspendRenderer();
            else if(level==TRIM_MEMORY_RUNNING_CRITICAL)trim(true);
        }
    };
    private boolean exportable,softRedrawRequested;private long visualEpoch,rasterEpoch=-1,softTicket;
    private final UniversalPresentation receipt=new UniversalPresentation();
    // Bookmark the camera belonging to the actual visible buffer, not the next pose
    // the simulation may already have computed while HWUI is acquiring that buffer.
    private static final class CameraPose {
        final double[] values=new double[7];boolean ortho;
        void capture(UniversalOrbit o,boolean projection){
            values[0]=o.x;values[1]=o.y;values[2]=o.z;values[3]=o.radius;
            values[4]=o.span;values[5]=o.yaw;values[6]=o.pitch;ortho=projection;
        }
        void copyFrom(CameraPose p){System.arraycopy(p.values,0,values,0,7);ortho=p.ortho;}
    }
    private final CameraPose queuedPose=new CameraPose(),latchedPose=new CameraPose();
    private boolean poseDirty;
    private boolean pending,disposed,playing,orthographic,reduce,presented;
    private int generation,reset,pickFrames,teachingStep=-1;
    private long lastTime,lastSoft;private double phase,cueStart,speed=1;
    private float px,py,oldSpan,downX,downY;private boolean dragged,multi;
    private final float slop;
    private final float[] projection=new float[16],look=new float[16],vp=new float[16];
    public static int quality(Context context){
        ActivityManager am=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
        return am==null||am.isLowRamDevice()||am.getMemoryClass()<128?0:(am.getMemoryClass()>=256?2:1);
    }
    public static int nodeBudget(Context c){int p=quality(c);return p==0?96:p==1?256:512;}
    public int revision(){return raw.hashCode();}
    private int statusRevision;
    public UniversalSurface(Context context){
        super(context);setClipChildren(true);setClipToPadding(true);setBackgroundColor(UniversalSoftware.BG);
        texture=new TextureView(context);texture.setOpaque(true);texture.setSurfaceTextureListener(this);
        markers=new Markers(context);addView(texture,new LayoutParams(-1,-1));addView(markers,new LayoutParams(-1,-1));
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        quality=quality(context);
        setClickable(true);setFocusable(true);setContentDescription("Interactive 3D model");
    }
    public void setExportable(boolean v){exportable=v;if(v&&model!=null)latest=new WeakReference<>(this);else if(!v&&latest.get()==this)latest.clear();}
    public void setListener(Listener l){listener=l;if(l!=null&&!status.equals("idle"))l.onStatus(status);}
    private void report(String current){if(!current.equals(status)||revision()!=statusRevision){status=current;statusRevision=revision();if(listener!=null)listener.onStatus(current);}}
    public void setScene(String scene){
        if(disposed||scene==null||scene.equals(raw))return;
        ++generation;cancelBuild();raw=scene;pickFrames=0;lastFailure=fallback?fallbackCause:"NONE";
        if(scene.isEmpty()){invalidatePresentation();spareRaster=null;spareMatrices=null;cancelSoftware();model=null;loaded="";playing=false;stopFrames();releaseGpu();softImage=null;softHits=null;markers.invalidate();lastFailure="NONE";report("idle");return;}
        if(scene.length()>512_000){fail("invalid","SCENE_SIZE");return;}
        if(scene.equals(loaded)&&model!=null&&presented){report(fallback?"software":"ready");return;}
        if(visibleStage())prepare();
    }
    public void setAsset(String id){
        if(id==null||id.isEmpty()||disposed)return;
        if(!id.matches("[0-9a-f]{64}")){fail("invalid","ASSET_HANDLE");return;}
        String key="asset:"+id;if(key.equals(raw))return;
        ++generation;cancelBuild();raw=key;pickFrames=0;lastFailure=fallback?fallbackCause:"NONE";if(visibleStage())prepare();
    }
    private void cancelBuild(){if(build!=null){build.cancel(true);WORKER.remove((Runnable)build);build=null;}}
    private void prepare(){
        if(disposed||raw.isEmpty())return;cancelBuild();final int token=generation;final String next=raw;final int renderQuality=lowMemory?0:quality;
        report("preparing");
        try{build=WORKER.submit(()->{
            try{UniversalPrepared parsed=next.startsWith("asset:")?
                    new UniversalPrepared(next,UniversalAssetFiles.read(getContext(),next.substring(6))):new UniversalPrepared(next,renderQuality);
                if(Thread.currentThread().isInterrupted())return;
                main.post(()->{if(valid(token)){build=null;install(parsed,next);}});
            }catch(Exception|OutOfMemoryError error){
                String reason="SCENE_PREPARE_"+failureKind(error);
                main.post(()->{if(valid(token)){build=null;fail("invalid",reason);}});
            }
        });}catch(RejectedExecutionException e){fail("busy","SCENE_QUEUE_BUSY");}
    }
    private boolean valid(int token){return !disposed&&isAttachedToWindow()&&generation==token;}
    private void install(UniversalPrepared next,String nextRaw){
        boolean same=model!=null&&model.id.equals(next.id);
        // setScene("") can deliberately discard the old engine while keeping the TextureView.
        if(gpu==null&&!fallback&&surface!=null&&visibleStage())ensureGpu(true);
        if(gpu!=null){try{gpu.load(next);}
            catch(IllegalArgumentException invalid){fail("invalid",gpuFailure("LOAD",invalid));return;}
            catch(RuntimeException|LinkageError e){useSoftware(gpuFailure("LOAD",e));}}
        cancelSoftware();model=next;loaded=nextRaw;invalidatePresentation();softHits=null;softImage=null;
        if(!same){phase=0;cueStart=0;orbit.frame(next.center[0],next.center[1],next.center[2],next.radius,false);orbit.yaw=.65;orbit.pitch=.26;}
        if(!same&&!focus.isEmpty())focus(focus);
        if(exportable)latest=new WeakReference<>(this);if(next.imported&&fallback){fail("unavailable",fallbackCause);return;}requestFrame();
    }
    public void setState(String json){
        if(disposed||json==null||json.length()>12000)return;
        try{
            JSONObject obj=new JSONObject(json);
            boolean run=obj.optBoolean("playing",false),ortho="orthographic".equals(obj.optString("projection","perspective"));
            double rate=obj.optDouble("speed",1);if(!Double.isFinite(rate)||rate<0||rate>8)return;
            String target=obj.optString("focus","");int rn=obj.optInt("reset",0);
            JSONArray list=obj.optJSONArray("highlight");if(list!=null&&list.length()>128)return;
            LinkedHashSet<String> next=new LinkedHashSet<>();
            if(list!=null)for(int i=0;i<list.length();i++)next.add(list.getString(i));
            Object cue=obj.opt("teachingStep");
            int step=cue instanceof Integer && (Integer)cue>=0 && (Integer)cue<=31?(Integer)cue:-1;
            boolean motionReduced=obj.optBoolean("reducedMotion",false);
            if(playing==run && speed==rate && orthographic==ortho && reduce==motionReduced &&
                teachingStep==step && reset==rn && focus.equals(target) && highlights.equals(next))return;
            if(teachingStep!=step){teachingStep=step;cueStart=phase;}
            playing=run;speed=rate;orthographic=ortho;reduce=motionReduced;
            highlights.clear();highlights.addAll(next);
            if(rn!=reset&&model!=null){orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,false);orbit.yaw=.65;orbit.pitch=.26;}
            reset=rn;if(!focus.equals(target)){focus=target;focus(target);}
            lastTime=0;invalidatePresentation();requestFrame();
        }catch(JSONException ignored){}
    }
    private void focus(String id){
        if(model==null)return;
        if(id.isEmpty()){orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,!reduce);return;}
        UniversalPrepared.Node n=model.byId.get(id);if(n==null||!n.shown)return;
        double radius=Math.sqrt(n.s[0]*n.s[0]+n.s[1]*n.s[1]+n.s[2]*n.s[2])*.65;
        orbit.frame(n.world[12],n.world[13],n.world[14],Math.max(model.radius*.045,radius),!reduce);
    }
    private boolean visibleStage(){return !disposed && isAttachedToWindow() && isShown() && getWindowVisibility()==VISIBLE;}
    private String gpuSupportFailure(){
        if(!isHardwareAccelerated())return "GPU_NO_WINDOW_ACCEL";
        ActivityManager am=(ActivityManager)getContext().getSystemService(Context.ACTIVITY_SERVICE);
        return am!=null&&am.getDeviceConfigurationInfo().reqGlEsVersion<0x30000?"GPU_GLES_VERSION":null;
    }
    private void invalidatePresentation(){
        ++visualEpoch;presented=false;receipt.invalidate();
    }
    private void ensureGpu(boolean installing){
        if(!visibleStage()||gpu!=null||surface==null||!surface.isValid()||fallback||(!installing&&model==null))return;
        String stage="SUPPORT";
        try{
            String unsupported=gpuSupportFailure();
            if(unsupported!=null){useSoftware(unsupported);return;}
            stage="CREATE";
            gpu=new UniversalFilament();gpu.create(surface,lowMemory?0:quality);
            stage="RESIZE";gpu.resize(texture.getWidth(),texture.getHeight());
            // When install() already owns a newly prepared scene, do not load the
            // prior scene into a new engine first. A hidden/stale old asset must
            // not force the new valid scene onto CPU fallback.
            if(!installing&&model!=null&&loaded.equals(raw)){
                stage="RESTORE";
                if(loaded.equals(raw))report("preparing");
                boolean needFit=model.imported&&!model.measuredImportBounds;
                gpu.load(model);
                if(needFit)orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,false);
            }
            invalidatePresentation();
        }catch(RuntimeException|LinkageError e){useSoftware(gpuFailure(stage,e));}
    }
    private void releaseGpu(){if(gpu!=null){receipt.newProducer(false);UniversalFilament old=gpu;gpu=null;try{old.close();}catch(RuntimeException|LinkageError ignored){}}}
    private void useSoftware(String reason){
        releaseGpu();fallback=true;fallbackCause=reason;lastFailure=reason;
        invalidatePresentation();texture.setAlpha(0);lastSoft=0;requestFrame();
    }
    private void resetFallback(){
        fallback=false;fallbackCause="NONE";lastFailure="NONE";texture.setAlpha(1);
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){
        if(disposed)return;releaseGpu();if(surface!=null)surface.release();
        activeTexture=st;receipt.newProducer(true);surface=new Surface(st);resetFallback();invalidatePresentation();ensureGpu(false);requestFrame();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){
        if(st!=activeTexture||surface==null||w<=0||h<=0)return;
        // Filament v1.75 UiHelper recreates the EGLSurface on a TextureView resize
        // after draining queued frames. A viewport-only update can keep an invalid
        // old native buffer after rotation; repair the swap chain without changing
        // the scene/camera. Ignore stale callbacks from a prior SurfaceTexture.
        if(gpu!=null)try{receipt.newProducer(false);gpu.resizeSurface(surface,w,h);}
            catch(RuntimeException|LinkageError e){useSoftware(gpuFailure("RESIZE",e));}
        invalidatePresentation();requestFrame();
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){
        if(st!=activeTexture)return true;
        stopFrames();releaseGpu();cancelSoftware();activeTexture=null;
        if(surface!=null){surface.release();surface=null;}invalidatePresentation();return true;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st){
        if(st!=activeTexture||disposed||gpu==null)return;
        receipt.textureUpdated();
        // TextureView.applyUpdate queues a DeferredLayerUpdater and invokes this listener
        // before RenderThread necessarily dequeues the new buffer. Observe again on the
        // next vsync even if an idle/static scene never generates another listener callback.
        if(receipt.inFlight())requestFrame();
    }
    private boolean observeLatch(){
        if(!receipt.needsLatchCheck()||!visibleStage()||gpu==null||model==null||
                activeTexture==null||activeTexture!=texture.getSurfaceTexture())return false;
        if(receipt.observe(activeTexture.getTimestamp())!=UniversalPresentation.CURRENT||!loaded.equals(raw))return false;
        latchedPose.copyFrom(queuedPose);presented=true;lastFailure="NONE";report("ready");return true;
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(disposed)return;
        if(!callbacksRegistered){getContext().getApplicationContext().registerComponentCallbacks(memoryCallbacks);callbacksRegistered=true;}
        wakeRenderer();
    }
    private void unregisterMemory(){if(callbacksRegistered){getContext().getApplicationContext().unregisterComponentCallbacks(memoryCallbacks);callbacksRegistered=false;}}
    @Override protected void onDetachedFromWindow(){
        main.removeCallbacks(suspendIfHidden);unregisterMemory();suspendRenderer();super.onDetachedFromWindow();
    }
    private void suspendRenderer(){
        cancelBuild();generation++;stopFrames();cancelSoftware();releaseGpu();invalidatePresentation();
        softImage=null;softHits=null;spareRaster=null;spareMatrices=null;
        // TextureView destruction is not guaranteed on a long background pause.
        // A transient driver/frame failure should get one clean attempt on the
        // *next* visible epoch, but never loop/retry on every frame or after a
        // permanent unsupported-window/API failure.
        if(fallback&&!"GPU_NO_WINDOW_ACCEL".equals(fallbackCause)&&
            !"GPU_GLES_VERSION".equals(fallbackCause)&&!fallbackCause.endsWith("_LINKAGE"))resetFallback();
    }
    private void trim(boolean constrained){
        if(disposed)return;if(!visibleStage()){suspendRenderer();return;}
        if(constrained&&!lowMemory){
            lowMemory=true;cancelSoftware();spareRaster=null;spareMatrices=null;
            // Keep the user's recipe, camera, and local edits; reconstruct its GPU with low-RAM options.
            releaseGpu();invalidatePresentation();ensureGpu(false);requestFrame();
        }
    }
    private void wakeRenderer(){
        if(!visibleStage())return;main.removeCallbacks(suspendIfHidden);
        if(!raw.isEmpty()&&!raw.equals(loaded)&&build==null)prepare();
        ensureGpu(false);requestFrame();
    }
    private void visibilityChanged(){
        if(main==null||texture==null||disposed)return;
        if(visibleStage())wakeRenderer();
        else {stopFrames();invalidatePresentation();main.removeCallbacks(suspendIfHidden);main.postDelayed(suspendIfHidden,1200);}
    }
    @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);visibilityChanged();}
    @Override protected void onVisibilityChanged(android.view.View changed,int visibility){super.onVisibilityChanged(changed,visibility);visibilityChanged();}
    private void cancelSoftware(){softRedrawRequested=false;softTicket++;if(softJob!=null){softJob.cancel(true);WORKER.remove((Runnable)softJob);softJob=null;}softwareBusy=false;}
    public void release(){
        if(disposed)return;disposed=true;main.removeCallbacks(suspendIfHidden);unregisterMemory();suspendRenderer();
        if(surface!=null){surface.release();surface=null;}activeTexture=null;listener=null;
        if(latest.get()==this)latest.clear();model=null;raw="";loaded="";softImage=null;softHits=null;
    }
    private boolean runnable(){return !disposed&&model!=null&&isAttachedToWindow()&&isShown()&&getWindowVisibility()==VISIBLE&&getWidth()>0&&getHeight()>0;}
    private void requestFrame(){if(pending||!runnable())return;pending=true;Choreographer.getInstance().postFrameCallback(this);}
    private void stopFrames(){if(pending)Choreographer.getInstance().removeFrameCallback(this);pending=false;lastTime=0;pickFrames=0;}
    @Override public void doFrame(long time){
        pending=false;if(!runnable()||!loaded.equals(raw)||(!fallback&&gpu==null))return;
        double dt=lastTime==0?0:Math.max(0,Math.min(.08,(time-lastTime)*1e-9));lastTime=time;
        boolean animate=playing&&!reduce&&(model.hasAnimation||(gpu!=null&&gpu.hasImportedClip()))&&speed>0;
        if(animate||orbit.moving)poseDirty=true;
        if(animate)phase+=dt*speed;orbit.advance(dt);
        if(fallback&&model.imported){fail("unavailable",fallbackCause);return;}
        if(fallback&&softwareBusy){softRedrawRequested=true;return;}
        double drawPhase=UniversalMotion.lessonTime(model.id,teachingStep,phase-cueStart,phase);
        model.evaluate(drawPhase);updateViewProjection();
        if(fallback){
            if(lastSoft==0||time-lastSoft>=50_000_000){drawSoftware();lastSoft=time;}
            else {requestFrame();return;}
        }else{
            try{
                boolean didLatch=observeLatch();
                if(didLatch&&!poseDirty&&!animate&&!orbit.moving&&pickFrames==0){lastTime=0;markers.invalidate();return;}
                long now=System.nanoTime();receipt.beginWait(now);
                String failure=receipt.failure(now);
                if(failure!=null){useSoftware(failure);return;}
                // Never flood the queue or block Android's UI thread waiting for a GPU
                // fence. Camera input/animation coalesce to the most recent state.
                if(receipt.inFlight()){requestFrame();return;}
                long tag=receipt.nextTag(time),before=activeTexture.getTimestamp();
                if(!gpu.frame(time,tag,model,orbit,orthographic,drawPhase)){requestFrame();return;}
                receipt.accepted(tag,before,System.nanoTime());
                queuedPose.capture(orbit,orthographic);poseDirty=false;
            }catch(RuntimeException|LinkageError error){useSoftware(gpuFailure("FRAME",error));return;}
        }
        markers.invalidate();
        if(pickFrames>0)pickFrames--;
        if(animate||orbit.moving||pickFrames>0||(!fallback&&(!presented||receipt.inFlight())))requestFrame();else lastTime=0;
    }
    private void updateViewProjection(){
        double aspect=(double)getWidth()/Math.max(1,getHeight()),d=orbit.distance(aspect);
        double range=model.radius,centerDist=Math.hypot(Math.hypot(orbit.x-model.center[0],orbit.y-model.center[1]),orbit.z-model.center[2]);
        float near=(float)Math.max(.00005,Math.min(d*.035,range*.025)),far=(float)Math.max(near*10,d+centerDist+range*5);
        UniversalMatrices.camera(vp,look,projection,orbit,aspect,near,far,orthographic,eye);
    }
    private void drawSoftware(){
        if(softwareBusy)return;final int token=generation;UniversalPrepared data=model;
        final float[][] transforms=spareMatrices!=null&&spareMatrices.length==data.nodes.length?
            spareMatrices:new float[data.nodes.length][16];spareMatrices=null;
        final UniversalSoftware raster=spareRaster!=null?spareRaster:new UniversalSoftware();spareRaster=null;
        for(int i=0;i<transforms.length;i++)UniversalMatrices.multiply(transforms[i],vp,data.nodes[i].world);
        queuedPose.capture(orbit,orthographic);
        softwareBusy=true;final long ticket=++softTicket,epoch=visualEpoch;
        try{softJob=WORKER.submit(()->{
            boolean ok=true;
            try{raster.render(data,transforms);}catch(RuntimeException e){ok=false;}
            final boolean success=ok;
            main.post(()->{
                if(ticket!=softTicket)return;softwareBusy=false;softJob=null;if(!valid(token)||model!=data||epoch!=visualEpoch){requestFrame();return;}
                if(!success){fail("unavailable","SOFTWARE_RENDER_FAILED");return;}
                if(softImage==null)softImage=Bitmap.createBitmap(UniversalSoftware.SIZE,UniversalSoftware.SIZE,Bitmap.Config.ARGB_8888);
                softImage.setPixels(raster.pixels,0,UniversalSoftware.SIZE,0,0,UniversalSoftware.SIZE,UniversalSoftware.SIZE);
                if(softHits==null||softHits.length!=raster.hits.length)softHits=new int[raster.hits.length];
                System.arraycopy(raster.hits,0,softHits,0,softHits.length);
                latchedPose.copyFrom(queuedPose);spareRaster=raster;spareMatrices=transforms;rasterEpoch=epoch;markers.invalidate();
                if(softRedrawRequested){softRedrawRequested=false;requestFrame();}
            });
        });}catch(RejectedExecutionException e){softwareBusy=false;fail("busy","SOFTWARE_QUEUE_BUSY");}
    }
    private final class Markers extends android.view.View{
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Rect bounds=new Rect();
        Markers(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);if(model==null){canvas.drawColor(UniversalSoftware.BG);return;}
            if(fallback&&softImage!=null){
                p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);bounds.set(0,0,getWidth(),getHeight());canvas.drawBitmap(softImage,null,bounds,p);
                if(loaded.equals(raw)&&!presented&&rasterEpoch==visualEpoch){final int token=generation;presented=true;post(()->{if(valid(token)&&fallback&&presented&&loaded.equals(raw))report("software");});}
            }
            float density=getResources().getDisplayMetrics().density;
            for(String id:highlights){
                UniversalPrepared.Node n=model.byId.get(id);if(n==null||!n.shown)continue;
                float x=n.world[12],y=n.world[13],z=n.world[14],w=vp[3]*x+vp[7]*y+vp[11]*z+vp[15];
                if(w<=0)continue;
                float u=(.5f+.5f*(vp[0]*x+vp[4]*y+vp[8]*z+vp[12])/w)*getWidth();
                float v=(.5f-.5f*(vp[1]*x+vp[5]*y+vp[9]*z+vp[13])/w)*getHeight();
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2*density);p.setColor(0xff7de4ff);
                canvas.drawCircle(u,v,8*density,p);canvas.drawLine(u+6*density,v-6*density,u+17*density,v-17*density,p);
            }
        }
    }
    private static UniversalSurface exactPresented(String exact){
        UniversalSurface s=latest.get();
        return Looper.myLooper()==Looper.getMainLooper()&&s!=null&&s.exportable&&s.runnable()&&s.presented&&
            exact!=null&&exact.equals(s.raw)&&exact.equals(s.loaded)?s:null;
    }
    /** Seven finite numeric camera values and projection; no scene contents or surface pixels. */
    public static String cameraBookmark(String exactScene){
        UniversalSurface s=exactPresented(exactScene);if(s==null)return null;
        try{
            JSONArray view=new JSONArray();for(double v:s.latchedPose.values)view.put(v);
            return new JSONObject().put("version",1).put("projection",s.latchedPose.ortho?"orthographic":"perspective").put("view",view).toString();
        }catch(JSONException bad){return null;}
    }
    /** A single local viewer command, no screen capture, retained pixel buffer
     * or permission. Validate exact document and window on the UI thread. */
    public static boolean moveCamera(String exactScene,String action){
        UniversalSurface s=exactPresented(exactScene);if(s==null||!s.orbit.moveFromPresented(s.latchedPose.values,action))return false;
        s.invalidatePresentation();s.report("preparing");s.requestFrame();return true;
    }
    public static boolean restoreCamera(String exactScene,String bookmark){
        UniversalSurface s=exactPresented(exactScene);if(s==null||bookmark==null||bookmark.length()>1024)return false;
        try{
            JSONObject obj=new JSONObject(bookmark);Object v=obj.get("version");
            if(obj.length()!=3||!(v instanceof Integer)||((Integer)v)!=1)return false;
            String projection=obj.getString("projection");if(!"perspective".equals(projection)&&!"orthographic".equals(projection))return false;
            JSONArray view=obj.getJSONArray("view");if(view.length()!=7)return false;
            double[] values=new double[7];for(int i=0;i<7;i++){Object n=view.get(i);if(!(n instanceof Number))return false;values[i]=((Number)n).doubleValue();}
            if(!s.orbit.restore(values))return false;
            s.orthographic="orthographic".equals(projection);s.invalidatePresentation();s.report("preparing");s.requestFrame();return true;
        }catch(JSONException malformed){return false;}
    }
    /** Must be called on main thread in the foreground, before the user picks an export location. */
    public static Bitmap presentedBitmap(String exactScene){return capturePresented(exactScene,false);}
    /** Shelf/bookmark path: read directly into the user's thumbnail, not an
     * export-sized temporary bitmap. Both paths share the real frame gate. */
    public static Bitmap presentedThumbnail(String exactScene){return capturePresented(exactScene,true);}
    private static Bitmap capturePresented(String exactScene,boolean preview){
        UniversalSurface s=exactPresented(exactScene);if(s==null)return null;
        UniversalCaptureSize size=UniversalCaptureSize.of(s.getWidth(),s.getHeight(),preview);if(size==null)return null;
        int w=size.width,h=size.height;
        Bitmap b=s.fallback?Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888):s.texture.getBitmap(w,h);
        if(b==null)return null;Canvas c=new Canvas(b);c.scale((float)w/s.getWidth(),(float)h/s.getHeight());s.markers.draw(c);return b;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){return true;}
    @Override public boolean onTouchEvent(MotionEvent event){
        if(model==null||disposed)return false;
        int act=event.getActionMasked(),n=event.getPointerCount();
        if(act==MotionEvent.ACTION_DOWN){px=downX=event.getX();py=downY=event.getY();multi=false;dragged=false;oldSpan=0;getParent().requestDisallowInterceptTouchEvent(true);return true;}
        if(act==MotionEvent.ACTION_POINTER_DOWN){multi=true;oldSpan=0;return true;}
        if(act==MotionEvent.ACTION_POINTER_UP){oldSpan=0;int left=event.getActionIndex()==0?1:0;px=event.getX(left);py=event.getY(left);return true;}
        if(act==MotionEvent.ACTION_MOVE){
            float x=event.getX(),y=event.getY();boolean changed=false;
            if(n>1){float bx=event.getX(1),by=event.getY(1),span=(float)Math.hypot(x-bx,y-by);x=(x+bx)*.5f;y=(y+by)*.5f;
                if(oldSpan>1&&span>1){orbit.pan(x-px,y-py,getWidth(),getHeight());orbit.zoom(span/oldSpan);changed=true;}oldSpan=span;
            }else if(dragged||Math.hypot(x-downX,y-downY)>slop){dragged=true;orbit.orbit(x-px,y-py);changed=true;}
            px=x;py=y;if(changed){invalidatePresentation();requestFrame();}return true;
        }
        if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);
            if(act==MotionEvent.ACTION_UP&&!multi&&!dragged&&Math.hypot(event.getX()-downX,event.getY()-downY)<=slop){performClick();select(event.getX(),event.getY());}return true;
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private void select(float x,float y){
        if(!presented||!runnable()||!loaded.equals(raw))return;int token=generation;long selectedEpoch=visualEpoch;
        if(fallback){if(softHits!=null){int ix=Math.max(0,Math.min(223,(int)(x*224/getWidth()))),iy=Math.max(0,Math.min(223,(int)(y*224/getHeight())));
            int hit=softHits[iy*224+ix];if(hit>=0&&hit<model.nodes.length&&listener!=null)listener.onPick(model.nodes[hit].id);}}
        else if(gpu!=null){gpu.pick(x,y,id->{if(valid(token)&&visualEpoch==selectedEpoch&&presented&&runnable()&&loaded.equals(raw)&&model.byId.containsKey(id)&&listener!=null)listener.onPick(id);});pickFrames=6;requestFrame();}
    }
}
