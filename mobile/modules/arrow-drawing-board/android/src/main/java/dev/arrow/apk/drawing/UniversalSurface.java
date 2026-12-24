package dev.arrow.apk.drawing;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.*;

import android.os.Build;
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
    private final LinkedHashSet<String> highlights=new LinkedHashSet<>();
    private UniversalPrepared model; private Future<?> build,softJob;
    private UniversalFilament gpu;private Surface surface;
    private Bitmap softImage;private int[] softHits;private boolean fallback,softwareBusy;
    private boolean exportable;private long softTicket,firstSubmittedNanos;
    private boolean pending,disposed,playing,orthographic,reduce, submitted,presented;
    private int generation,reset,pickFrames;
    private long lastTime,lastSoft,unpresentedSince;private double phase,speed=1;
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
        ++generation;cancelBuild();raw=scene;pickFrames=0;
        if(scene.isEmpty()){cancelSoftware();model=null;loaded="";playing=false;stopFrames();releaseGpu();softImage=null;softHits=null;markers.invalidate();report("idle");return;}
        if(scene.length()>512_000){report("invalid");return;}
        if(scene.equals(loaded)&&model!=null&&presented){report(fallback?"software":"ready");return;}
        if(isAttachedToWindow())prepare();
    }
    public void setAsset(String id){
        if(id==null||id.isEmpty()||disposed)return;
        if(!id.matches("[0-9a-f]{64}")){report("invalid");return;}
        String key="asset:"+id;if(key.equals(raw))return;
        ++generation;cancelBuild();raw=key;pickFrames=0;if(isAttachedToWindow())prepare();
    }
    private void cancelBuild(){if(build!=null){build.cancel(true);WORKER.remove((Runnable)build);build=null;}}
    private void prepare(){
        if(disposed||raw.isEmpty())return;cancelBuild();final int token=generation;final String next=raw;
        report("preparing");
        try{build=WORKER.submit(()->{
            try{UniversalPrepared parsed=next.startsWith("asset:")?
                    new UniversalPrepared(next,UniversalAssetFiles.read(getContext(),next.substring(6))):new UniversalPrepared(next,quality);
                if(Thread.currentThread().isInterrupted())return;
                main.post(()->{if(valid(token)){build=null;install(parsed,next);}});
            }catch(Exception|OutOfMemoryError error){main.post(()->{if(valid(token)){build=null;report("invalid");}});}
        });}catch(RejectedExecutionException e){report("busy");}
    }
    private boolean valid(int token){return !disposed&&isAttachedToWindow()&&generation==token;}
    private void install(UniversalPrepared next,String nextRaw){
        boolean same=model!=null&&model.id.equals(next.id);
        // setScene("") can deliberately discard the old engine while keeping the TextureView.
        if(gpu==null&&!fallback&&surface!=null)ensureGpu();
        if(gpu!=null){try{gpu.load(next);}catch(IllegalArgumentException invalid){report("invalid");return;}catch(RuntimeException|LinkageError e){useSoftware();}}
        cancelSoftware();model=next;loaded=nextRaw;submitted=false;presented=false;firstSubmittedNanos=0;unpresentedSince=0;softHits=null;softImage=null;
        if(!same){phase=0;orbit.frame(next.center[0],next.center[1],next.center[2],next.radius,false);orbit.yaw=.65;orbit.pitch=.26;}
        if(!same&&!focus.isEmpty())focus(focus);
        if(exportable)latest=new WeakReference<>(this);if(next.imported&&fallback){report("unavailable");return;}requestFrame();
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
            playing=run;speed=rate;orthographic=ortho;reduce=obj.optBoolean("reducedMotion",false);
            highlights.clear();highlights.addAll(next);
            if(rn!=reset&&model!=null){orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,false);orbit.yaw=.65;orbit.pitch=.26;}
            reset=rn;if(!focus.equals(target)){focus=target;focus(target);}
            lastTime=0;requestFrame();
        }catch(JSONException ignored){}
    }
    private void focus(String id){
        if(model==null)return;
        if(id.isEmpty()){orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,!reduce);return;}
        UniversalPrepared.Node n=model.byId.get(id);if(n==null||!n.shown)return;
        double radius=Math.sqrt(n.s[0]*n.s[0]+n.s[1]*n.s[1]+n.s[2]*n.s[2])*.65;
        orbit.frame(n.world[12],n.world[13],n.world[14],Math.max(model.radius*.045,radius),!reduce);
    }
    private void ensureGpu(){
        if(disposed||gpu!=null||surface==null||fallback)return;
        try{
            gpu=new UniversalFilament();gpu.create(surface,quality);gpu.resize(getWidth(),getHeight());
            if(model!=null){gpu.load(model);if(model.imported)orbit.frame(model.center[0],model.center[1],model.center[2],model.radius,false);}
        }catch(RuntimeException|LinkageError e){useSoftware();}
    }
    private void releaseGpu(){if(gpu!=null){try{gpu.close();}catch(RuntimeException ignored){}gpu=null;}}
    private void useSoftware(){releaseGpu();fallback=true;submitted=false;presented=false;texture.setAlpha(0);lastSoft=0;requestFrame();}
    @Override public void onSurfaceTextureAvailable(SurfaceTexture st,int w,int h){
        if(disposed)return;if(surface!=null)surface.release();
        surface=new Surface(st);ensureGpu();requestFrame();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h){if(gpu!=null)gpu.resize(w,h);requestFrame();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st){stopFrames();releaseGpu();if(surface!=null){surface.release();surface=null;}submitted=false;presented=false;firstSubmittedNanos=0;return true;}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st){
        if(!disposed&&gpu!=null&&submitted&&model!=null&&loaded.equals(raw)&&st.getTimestamp()>=firstSubmittedNanos){presented=true;submitted=false;unpresentedSince=0;report("ready");}
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(disposed)return;
        ActivityManager am=(ActivityManager)getContext().getSystemService(Context.ACTIVITY_SERVICE);
        if(!isHardwareAccelerated()||(am!=null&&am.getDeviceConfigurationInfo().reqGlEsVersion<0x30000))useSoftware();
        if(!raw.isEmpty()&&!raw.equals(loaded))prepare();ensureGpu();requestFrame();}
    @Override protected void onDetachedFromWindow(){
        cancelBuild();generation++;stopFrames();releaseGpu();cancelSoftware();super.onDetachedFromWindow();
    }
    @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);if(v==VISIBLE)requestFrame();else stopFrames();}
    @Override protected void onVisibilityChanged(android.view.View changed,int visibility){super.onVisibilityChanged(changed,visibility);if(visibility==VISIBLE)requestFrame();else stopFrames();}
    private void cancelSoftware(){softTicket++;if(softJob!=null){softJob.cancel(true);WORKER.remove((Runnable)softJob);softJob=null;}softwareBusy=false;}
    public void release(){
        disposed=true;++generation;cancelBuild();cancelSoftware();stopFrames();releaseGpu();listener=null;
        if(latest.get()==this)latest.clear();model=null;raw="";loaded="";softImage=null;softHits=null;
    }
    private boolean runnable(){return !disposed&&model!=null&&isAttachedToWindow()&&isShown()&&getWindowVisibility()==VISIBLE&&getWidth()>0&&getHeight()>0;}
    private void requestFrame(){if(pending||!runnable())return;pending=true;Choreographer.getInstance().postFrameCallback(this);}
    private void stopFrames(){if(pending)Choreographer.getInstance().removeFrameCallback(this);pending=false;lastTime=0;pickFrames=0;unpresentedSince=0;}
    @Override public void doFrame(long time){
        pending=false;if(!runnable()||(!fallback&&gpu==null))return;
        double dt=lastTime==0?0:Math.max(0,Math.min(.08,(time-lastTime)*1e-9));lastTime=time;
        boolean animate=playing&&!reduce&&model.hasAnimation&&speed>0;
        if(animate)phase+=dt*speed;orbit.advance(dt);
        if(fallback&&model.imported){report("unavailable");return;}
        if(fallback&&softwareBusy){requestFrame();return;}
        model.evaluate(phase);updateViewProjection();
        if(fallback){
            if(lastSoft==0||time-lastSoft>=50_000_000){drawSoftware();lastSoft=time;}
            else {requestFrame();return;}
        }else{
            try{
                if(!presented){
                    // Some vendor drivers accept submissions but never present a usable texture.
                    if(unpresentedSince==0)unpresentedSince=time;
                    else if(time-unpresentedSince>8_000_000_000L){useSoftware();return;}
                }
                if(!gpu.frame(time,model,orbit,orthographic)){requestFrame();return;}
                if(firstSubmittedNanos==0)firstSubmittedNanos=time;submitted=true;
            }catch(RuntimeException|LinkageError error){useSoftware();return;}
        }
        markers.invalidate();
        if(pickFrames>0)pickFrames--;
        if(animate||orbit.moving||pickFrames>0||(!fallback&&!presented))requestFrame();else lastTime=0;
    }
    private void updateViewProjection(){
        double aspect=(double)getWidth()/Math.max(1,getHeight()),d=orbit.distance(aspect);
        double range=model.radius,centerDist=Math.hypot(Math.hypot(orbit.x-model.center[0],orbit.y-model.center[1]),orbit.z-model.center[2]);
        float near=(float)Math.max(.00005,Math.min(d*.035,range*.025)),far=(float)Math.max(near*10,d+centerDist+range*5);
        UniversalMatrices.camera(vp,look,projection,orbit,aspect,near,far,orthographic,eye);
    }
    private void drawSoftware(){
        if(softwareBusy)return;final int token=generation;UniversalPrepared data=model;
        float[][] transforms=new float[data.nodes.length][16];
        for(int i=0;i<transforms.length;i++)UniversalMatrices.multiply(transforms[i],vp,data.nodes[i].world);
        softwareBusy=true;final long ticket=++softTicket;
        try{softJob=WORKER.submit(()->{
            UniversalSoftware raster=new UniversalSoftware();boolean ok=true;
            try{raster.render(data,transforms);}catch(RuntimeException e){ok=false;}
            final boolean success=ok;
            main.post(()->{
                if(ticket!=softTicket)return;softwareBusy=false;softJob=null;if(!valid(token)||model!=data){requestFrame();return;}
                if(!success){report("unavailable");return;}
                if(softImage==null)softImage=Bitmap.createBitmap(UniversalSoftware.SIZE,UniversalSoftware.SIZE,Bitmap.Config.ARGB_8888);
                softImage.setPixels(raster.pixels,0,UniversalSoftware.SIZE,0,0,UniversalSoftware.SIZE,UniversalSoftware.SIZE);
                softHits=raster.hits;markers.invalidate();
            });
        });}catch(RejectedExecutionException e){softwareBusy=false;report("busy");}
    }
    private final class Markers extends android.view.View{
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Rect bounds=new Rect();
        Markers(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);if(model==null)return;
            if(fallback&&softImage!=null){
                p.setStyle(Paint.Style.FILL);p.setColor(Color.WHITE);bounds.set(0,0,getWidth(),getHeight());canvas.drawBitmap(softImage,null,bounds,p);
                if(loaded.equals(raw)&&!presented){final int token=generation;presented=true;post(()->{if(valid(token)&&fallback&&presented&&loaded.equals(raw))report("software");});}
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
    /** Must be called on main thread in the foreground, before the user picks an export location. */
    public static Bitmap presentedBitmap(String exactScene){
        UniversalSurface s=latest.get();
        if(s==null||!s.runnable()||!s.presented||!exactScene.equals(s.raw)||!exactScene.equals(s.loaded))return null;
        float factor=Math.min(1,1280f/Math.max(s.getWidth(),s.getHeight()));int w=Math.max(1,(int)(s.getWidth()*factor)),h=Math.max(1,(int)(s.getHeight()*factor));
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
            float x=event.getX(),y=event.getY();
            if(n>1){float bx=event.getX(1),by=event.getY(1),span=(float)Math.hypot(x-bx,y-by);x=(x+bx)*.5f;y=(y+by)*.5f;
                if(oldSpan>1&&span>1){orbit.pan(x-px,y-py,getWidth(),getHeight());orbit.zoom(span/oldSpan);}oldSpan=span;
            }else if(dragged||Math.hypot(x-downX,y-downY)>slop){dragged=true;orbit.orbit(x-px,y-py);}
            px=x;py=y;requestFrame();return true;
        }
        if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){getParent().requestDisallowInterceptTouchEvent(false);
            if(act==MotionEvent.ACTION_UP&&!multi&&!dragged&&Math.hypot(event.getX()-downX,event.getY()-downY)<=slop){performClick();select(event.getX(),event.getY());}return true;
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private void select(float x,float y){
        if(!presented||!runnable()||!loaded.equals(raw))return;int token=generation;
        if(fallback){if(softHits!=null){int ix=Math.max(0,Math.min(223,(int)(x*224/getWidth()))),iy=Math.max(0,Math.min(223,(int)(y*224/getHeight())));
            int hit=softHits[iy*224+ix];if(hit>=0&&hit<model.nodes.length&&listener!=null)listener.onPick(model.nodes[hit].id);}}
        else if(gpu!=null){gpu.pick(x,y,id->{if(valid(token)&&model.byId.containsKey(id)&&listener!=null)listener.onPick(id);});pickFrames=6;requestFrame();}
    }
}
